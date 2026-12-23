package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.Fec.Cycle;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.testrig.SimPtc2.Fault;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The PTC-II driver with a simulated modem. What is only guessed about the modem is listed in {@link SimPtc2}. */
@Execution(ExecutionMode.CONCURRENT)
class Ptc2DriverTest {

    private static final String RESTORE_FILE = "ptc2-restore.txt";
    private static final Fec NORMAL = Fec.pactor1(100, 2);

    @TempDir
    Path folder;
    private final SimAir[] air = SimAir.pair();
    private final SimPtc2 modem = new SimPtc2(air[0]);
    private final Ptc2Modem type = new Ptc2Modem();
    private final OptionValues options = new OptionValues();
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private final List<ModemDriver> drivers = new ArrayList<>();
    private ModemDriver driver;

    @AfterEach
    void nothingWasDoneThatMustNotBe() {
        drivers.forEach(d -> d.close(false));
        assertEquals(List.of(), modem.wrong);
    }

    private ModemDriver driver(SimPtc2 to, Path folder) {
        ModemDriver made = type.driver(new DriverContext(new DebugLog(folder), folder, () -> to, null, note -> {
        }));
        drivers.add(made);
        return made;
    }

    private OpenResult open() throws InterruptedException {
        driver = driver(modem, folder);
        return driver.open("n0aaa", options, prompts, heard);
    }

    private static void await(String what, BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 400; i++) {
            if (done.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Not in time: " + what);
    }

    /** What was sent since the last call, without the connect. */
    private List<String> sent() {
        List<String> sent = List.copyOf(modem.commands);
        modem.commands.clear();
        return sent;
    }

    // ---- connecting

    @Test
    void readsEverythingAtThePromptAndChangesThingsInHostmodeOnly() throws Exception {
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-II 4.0", "N0AAA"), open());
        assertTrue(modem.isInHostmode());
        assertEquals("", modem.typed.getFirst());
        assertEquals("JHOST4", modem.typed.getLast());
        assertEquals(63 + 2, modem.typed.size());
        // Only what isn't right already: Box and REMote are off, and there are no levels of the user's.
        assertEquals(List.of("I N0AAA", "#CMSG 0", "%L 0", "I"), sent());
        assertEquals("""
                MYCALL = N0CALL / N0AAA
                CMSG = 1 / 0
                LISTEN = 1 / 0
                """, saved());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(Ptc2Modem.PSK_LEVEL));
        assertEquals(200, type.modemsOwn(Ptc2Modem.FSK_LEVEL));
        assertEquals(44, type.noAnswerSeconds());

        driver.close(false);
        assertFalse(modem.isInHostmode());
        assertFalse(modem.isOpen());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // To see that they are back.
        assertEquals(List.of("", "MYCALL", "CMSG", "LISTEN"), modem.typed.subList(65, 69));
        assertFalse(driver.isOpen());
        driver.close(true);
    }

    private String saved() throws IOException {
        return Files.readString(folder.resolve(RESTORE_FILE)).lines().filter(line -> !line.startsWith("#"))
                .collect(Collectors.joining("\n", "", "\n"));
    }

    @Test
    void whatItChangesGoesBack() throws Exception {
        modem.licensed();
        for (String setting : List.of("LOCK", "BOX", "REMOTE", "HCR", "PDUPLEX")) {
            modem.set(setting, "1");
        }
        modem.set("LISTEN", "5");
        options.set(Ptc2Modem.PSK_LEVEL, 140);
        options.set(Ptc2Modem.FSK_LEVEL, 60);
        options.set(Ptc2Modem.HIGHEST_LEVEL, "Pactor-I");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        // The lock first, or none of the others would do anything.
        assertEquals(List.of("#LOCK 0", "I N0AAA", "#MYLEVEL 1", "#PSKAMPL 140", "#FSKAMPL 60", "#BOX 0", "#REMOTE 0",
                "#CMSG 0", "#HCR 0", "#PDUPLEX 0", "%L 0", "I"), sent());
        assertEquals("140", modem.get("PSKAMPL"));
        assertEquals("0", modem.get("REMOTE"));
        // The settings window goes on showing the modem's own.
        assertEquals(15, type.modemsOwn(Ptc2Modem.PSK_LEVEL));

        driver.setListen(true);
        assertEquals("1", modem.get("LISTEN"));
        assertTrue(saved().contains("LISTEN = 5 / 1"), saved());
        driver.close(true);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** The program ended without closing: the modem is in Hostmode, and has our values as its own. */
    @Test
    void afterACrashTheNextConnectKnowsTheModemsOwnValues() throws Exception {
        options.set(Ptc2Modem.PSK_LEVEL, 140);
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        assertEquals("140", modem.get("PSKAMPL"));
        assertTrue(modem.isInHostmode());

        // The user has cleared their own level meanwhile, so the modem gets its own back.
        options.set(Ptc2Modem.PSK_LEVEL, null);
        modem.commands.clear();
        assertTrue(open().connected());
        assertEquals(List.of("JHOST0", "#PSKAMPL 15", "I"), sent());
        assertEquals(15, type.modemsOwn(Ptc2Modem.PSK_LEVEL));
        assertEquals("""
                MYCALL = N0CALL / N0AAA
                CMSG = 1 / 0
                LISTEN = 1 / 0
                """, saved());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** At the prompt, what is typed could go out, so that has to end first. */
    @Test
    void aModemThatIsSendingInHostmodeIsStoppedFirst() throws Exception {
        modem.inHostmode().startFec();
        assertTrue(open().connected());
        assertEquals(List.of("#DD", "JHOST0", "I N0AAA", "#CMSG 0", "%L 0", "I"), sent());
        assertFalse(modem.onTheAir());
    }

    @Test
    void aModemThatWasJustSwitchedOn() throws Exception {
        modem.fresh();
        assertTrue(open().connected());
        assertEquals(63 + 2, modem.typed.size());
    }

    @Test
    void aPtc2eInItsUsualTerminalMode() throws Exception {
        modem.model("C").simpleTerminal();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-IIe 4.0", "N0AAA"), open());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(Ptc2Modem.PSK_LEVEL));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(modem.isInHostmode());
    }

    /** A real one did, right behind an answer, and that connect failed. */
    @Test
    void aModemThatReportsItsStatusInBetween() throws Exception {
        modem.reportsStatus();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("PTC-II 4.0", "N0AAA"), open());
        assertEquals(15, type.modemsOwn(Ptc2Modem.PSK_LEVEL));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        modem.simpleTerminal();
        assertTrue(open().connected());
    }

    /** The question comes before anything is changed. */
    @Test
    void anotherModelIsAskedAbout() throws Exception {
        modem.model("B");
        assertEquals(OpenResult.Outcome.CANCELLED, open().outcome());
        assertEquals(1, prompts.said.size());
        assertFalse(modem.isInHostmode());
        assertEquals(List.of(), modem.commands);
        driver = driver(modem, folder);
        assertEquals(OpenResult.connected("PTC-IIpro 4.0", "N0AAA"),
                driver.open("N0AAA", options, new RecordingPrompts(true), heard));
    }

    @Test
    void withoutALicenseThereIsNoPactorThree() throws Exception {
        modem.set("MYLEVEL", "3");
        assertTrue(open().connected());
        assertEquals("2", modem.get("MYLEVEL"));
        assertTrue(driver.fec().custom().stream().noneMatch(fec -> fec.level() == 3));
        assertThrows(IOException.class, () -> driver.sendFec("no", new Fec(3, 1, Cycle.SHORT, 1)));
        driver.close(false);
        assertEquals("3", modem.get("MYLEVEL"));

        modem.licensed();
        assertTrue(open().connected());
        assertEquals("3", modem.get("MYLEVEL"));
        assertEquals(List.of("Normal"), driver.fec().modes().stream().map(FecMode::name).toList());
        assertTrue(driver.fec().custom().contains(new Fec(3, 6, Cycle.LONG, 5)));
    }

    // ---- connecting when it can't

    @Test
    void noModem() throws Exception {
        modem.switchOff();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().startsWith("No answer from a PTC-II"), result.message());
        assertFalse(driver.isOpen());
    }

    @Test
    void aModemInAnotherMenuIsLeftAlone() throws Exception {
        modem.elsewhere();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("not with the PTC-II's prompt"), result.message());
        assertEquals(List.of("", "", ""), modem.typed);
    }

    /** Nothing may be typed where it could go to another station, not even a return. */
    @Test
    void aModemThatIsOnTheAirAtItsPromptIsLeftAlone() throws Exception {
        modem.startFec();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("PactorRATT didn't start"), result.message());
        assertEquals(List.of(), modem.typed);
    }

    /** The real one shows a call as standby, so the first version of the driver left Hostmode in the middle of it. */
    @Test
    void aCallIsEndedBeforeLeavingHostmode() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.call("N0XXX", false);
        await("the call", modem::onTheAir);
        assertEquals("calling", driver.linkState().modeName());
        assertEquals("The PTC-II is still busy.",
                assertThrows(IOException.class, () -> driver.call("N0YYY", false)).getMessage());
        assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        sent();
        driver.close(false);
        assertEquals(List.of("#DD", "%L 1", "#CMSG 1", "I N0CALL", "JHOST0"), sent());
        assertFalse(modem.onTheAir());
        assertEquals(own, modem.settings());
    }

    @Test
    void aCallsignTheModemWouldCutOff() throws Exception {
        driver = driver(modem, folder);
        assertEquals(OpenResult.Outcome.FAILED, driver.open("N0AAA/MOBILE", options, prompts, heard).outcome());
        assertEquals(List.of(), modem.typed);
        assertTrue(open().connected());
        assertThrows(IOException.class, () -> driver.call("N0AAA/MOBILE", false));
        assertThrows(IOException.class, () -> driver.call("N0AAA,3582.6", false));
    }

    @Test
    void audioLevelsOutOfRangeAreCaughtBeforeConnecting() {
        options.set(Ptc2Modem.PORT.port, "COM13");
        assertNull(type.notReady(options));
        options.set(Ptc2Modem.PSK_LEVEL, 1001);
        assertTrue(type.notReady(options).startsWith("PSK audio level (mV) must be 10 to 1000"));
        options.set(Ptc2Modem.PSK_LEVEL, 1000);
        options.set(Ptc2Modem.FSK_LEVEL, 9);
        assertTrue(type.notReady(options).startsWith("FSK"));
    }

    @Test
    void cancellingAConnectPutsEverythingBack() throws Exception {
        Map<String, String> own = modem.settings();
        for (int afterMs : List.of(200, 700, 1_200)) {
            AtomicReference<Object> end = new AtomicReference<>();
            Thread connecting = new Thread(() -> {
                try {
                    end.set(open());
                } catch (Throwable t) {
                    end.set(t);
                }
            });
            connecting.start();
            Thread.sleep(afterMs);
            connecting.interrupt();
            connecting.join(20_000);
            assertFalse(connecting.isAlive());
            if (end.get() instanceof OpenResult) {
                driver.close(false);
            } else {
                assertTrue(end.get() instanceof InterruptedException, "" + end.get());
            }
            assertFalse(modem.isInHostmode());
            assertFalse(modem.isOpen());
            assertEquals(own, modem.settings());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
    }

    @Test
    void aModemThatStopsAnswering() throws Exception {
        assertTrue(open().connected());
        modem.switchOff();
        await("the loss", () -> heard.only("lost").size() == 1);
        assertFalse(driver.isOpen());
        assertThrows(IOException.class, () -> driver.sendText("no"));
        assertTrue(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- a bad cable

    /** Every fault the protocol can put right, each during a command that must be carried out once. */
    @Test
    void aBadCableLosesAndRepeatsNothing() throws Exception {
        assertTrue(open().connected());
        sent();
        for (Fault fault : Fault.values()) {
            for (int i = 0; i < 4; i++) {
                modem.faults(fault);
                driver.macroCommand("#CWID " + i);
            }
        }
        assertEquals(16, sent().size());
        modem.faults(Fault.ANSWER_DAMAGED, Fault.LOST, Fault.ASKED_AGAIN, Fault.ANSWER_LOST);
        driver.macroCommand("#CWID 9");
        assertEquals(List.of("#CWID 9"), sent());
        assertEquals(List.of(), heard.only("lost"));
    }

    // ---- FEC

    @Test
    void sendsFecAndSaysWhenItIsOver() throws Exception {
        assertTrue(open().connected());
        sent();
        assertEquals("U 1*2 + 6 char(s) + D", driver.sendFec("CQ CQ", NORMAL));
        assertEquals(List.of("#U *2", "#U 1", "text 6", "#D"), sent());
        assertEquals(Mode.FEC, driver.linkState().mode());
        await("the end", () -> heard.only("fec").size() == 1);
        assertEquals(Mode.STANDBY, driver.linkState().mode());

        String longText = "0123456789".repeat(60);
        driver.sendFec(longText, new Fec(2, 400, Cycle.LONG, 1));
        assertEquals(List.of("#U *1", "#U 9", "text 256", "text 256", "text 89", "#D"), sent());
        await("the end", () -> heard.only("fec").size() == 2);
        // The modem names the station it was last linked with after each, which is no link that ended.
        Thread.sleep(400);
        assertEquals(List.of(), heard.only("down", "up", "call"));
        assertEquals("P-II 400", heard.states.stream().filter(s -> s.mode() == Mode.FEC && s.speed() != null)
                .toList().getLast().speed().label());
    }

    @Test
    void anAbortStopsFec() throws Exception {
        assertTrue(open().connected());
        driver.sendFec("0123456789".repeat(100), Fec.pactor1(100, 5));
        sent();
        List<String> told = new ArrayList<>();
        assertTrue(driver.abort(AbortWhat.FEC, progress(told)));
        assertEquals(List.of("attempted"), told);
        assertEquals(List.of("#DD"), sent());
        assertFalse(modem.onTheAir());
        await("the end", () -> heard.only("fec").size() == 1);
        // And it can send again.
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 2);
    }

    private static ModemDriver.AbortProgress progress(List<String> told) {
        return new ModemDriver.AbortProgress() {
            @Override
            public void attempted() {
                told.add("attempted");
            }

            @Override
            public void retrying() {
                told.add("retrying");
            }
        };
    }

    // ---- links, as far as they are known

    /** Two stations. {@code other} is any driver. */
    private void link(ModemDriver other, RecordingListener theirs) throws Exception {
        driver.call("N0BBB", false);
        await("the link", () -> heard.only("up").size() == 1 && theirs.only("up").size() == 1);
        assertEquals(List.of("up N0BBB"), heard.only("up"));
        assertEquals(List.of("up N0AAA"), theirs.only("up"));
        await("the roles", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);

        driver.sendText("hello\nthere");
        await("the text", () -> text(theirs).equals("hello\rthere\r"));
        driver.sendThenChangeover("over to you");
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        assertEquals("hello\rthere\rover to you\r", text(theirs));
        other.sendText("thanks");
        await("the answer", () -> text(heard).equals("thanks\r"));
        driver.seize();
        await("the seize", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);
        driver.changeoverNow();
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
    }

    private static Role role(RecordingListener from) {
        return from.states.stream().map(LinkState::role).filter(java.util.Objects::nonNull)
                .reduce((first, second) -> second).orElse(null);
    }

    private static String text(RecordingListener from) {
        return from.only("text").stream().map(e -> e.substring(5)).collect(Collectors.joining())
                .replace("\\r", "\r");
    }

    @Test
    void aLinkWithAnotherPtc() throws Exception {
        SimPtc2 theirModem = new SimPtc2(air[1]);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open("N0BBB", options, prompts, theirs).connected());
        assertTrue(open().connected());
        link(other, theirs);
        assertEquals("P-II 100", heard.states.stream().filter(s -> s.speed() != null).toList().getLast().speed().label());

        // As IRS, it has to take the link before it can end it.
        sent();
        assertEquals("%I, %C, then de N0AAA SK + D", driver.disconnectNow("de N0AAA SK"));
        assertEquals(List.of("%I", "%C", "text 12", "D"), sent());
        await("the end", () -> heard.only("down").size() == 1 && theirs.only("down").size() == 1);
        assertEquals(List.of("down DISCONNECTED fm N0BBB"), heard.only("down"));
        assertTrue(text(theirs).endsWith("de N0AAA SK\r"));

        // Again, with an abort.
        driver.call("N0BBB", true);
        await("the link", () -> heard.only("up").size() == 2);
        assertEquals("up N0BBB via LONGPATH", heard.only("up").getLast());
        assertTrue(driver.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        await("the end", () -> heard.only("down").size() == 2);
        Thread.sleep(300);
        assertEquals(2, heard.only("down").size());
        assertEquals(List.of(), theirModem.wrong);
    }

    /** The simulated modem would send its own text and take the link, as the manual says the real one does. */
    @Test
    void beingCalledDoesNotSendTheModemsOwnText() throws Exception {
        SimPtc2 theirModem = new SimPtc2(air[1]);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open("N0BBB", options, prompts, theirs).connected());
        assertTrue(open().connected());
        other.call("N0AAA", false);
        await("the link", () -> heard.only("up").size() == 1 && theirs.only("up").size() == 1);
        Thread.sleep(1_000);
        assertEquals(Role.IRS, role(heard));
        assertEquals("", text(theirs));
        assertTrue(other.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        await("the end", () -> !modem.onTheAir());

        // With it on, that is what would happen, so the test above means something.
        modem.set("CMSG", "1");
        other.call("N0AAA", false);
        await("the modem's own text", () -> text(theirs).equals(SimPtc2.CONNECT_TEXT));
        assertEquals(Role.ISS, role(heard));
    }

    @Test
    void aLinkWithAPk232() throws Exception {
        SimTnc theirTnc = new SimTnc(air[1], false);
        Path theirFolder = Files.createDirectory(folder.resolve("other"));
        Rig.knownFirmware(theirFolder);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = new Pk232Modem().driver(new DriverContext(new DebugLog(theirFolder), theirFolder,
                () -> theirTnc, null, note -> {
        }));
        drivers.add(other);
        assertTrue(other.open("N0BBB", new OptionValues(), prompts, theirs).connected());
        assertTrue(open().connected());
        link(other, theirs);
        assertEquals("P-I 100", heard.states.stream().filter(s -> s.speed() != null).toList().getLast().speed().label());
        other.sendThenDisconnect("bye");
        await("the end", () -> heard.only("down").size() == 1 && theirs.only("down").size() == 1);
        assertTrue(text(heard).endsWith("bye\r"));
    }

    @Test
    void aCallNobodyAnswers() throws Exception {
        assertTrue(open().connected());
        driver.call("N0XXX", false);
        await("the end", () -> heard.only("call").size() == 1);
        // The modem says so a moment before it stops.
        assertFalse(modem.onTheAir());
        driver.call("N0XXX", false);
        await("the call", () -> modem.onTheAir());
        sent();
        assertEquals("DD", driver.cancelCall());
        assertEquals(List.of("#DD"), sent());
        Thread.sleep(500);
        assertFalse(modem.onTheAir());
        assertEquals(1, heard.only("call").size());
        assertEquals(List.of(), heard.only("up", "down"));
    }

    @Test
    void listensForOthers() throws Exception {
        assertTrue(open().connected());
        air[1].send("FEC\tN0BBB\t*\t4351");
        Thread.sleep(300);
        assertEquals(List.of(), heard.only("text"));
        driver.setListen(true);
        assertEquals(Mode.LISTEN, driver.linkState().mode());
        air[1].send("FEC\tN0BBB\t*\t4351");
        await("the text", () -> text(heard).endsWith("CQ"));
        // It listens again by itself after FEC.
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 1);
        assertEquals(Mode.LISTEN, driver.linkState().mode());
        driver.setListen(false);
        assertEquals(Mode.STANDBY, driver.linkState().mode());
    }

    // ---- commands the user writes

    @Test
    void commandsFromMacrosAndTheDebugMonitor() throws Exception {
        assertTrue(open().connected());
        sent();
        driver.macroCommand("#CWID 1 2");
        driver.sendTyped(List.of(" %V "));
        assertEquals(List.of("#CWID 1 2", "%V"), sent());
        for (String refused : List.of("JHOST0", "#RESTART", "PSKA 100")) {
            assertThrows(IOException.class, () -> driver.macroCommand(refused), refused);
            assertThrows(IOException.class, () -> driver.sendTyped(List.of(refused)), refused);
        }
        assertEquals("stay", assertThrows(IOException.class, () -> driver.macroCommand("jhost0")).getMessage()
                .replaceAll(".*(stay).*", "$1"));
        assertEquals(List.of(), sent());
        assertTrue(modem.isInHostmode());
    }
}
