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
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.dragon.DragonModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.testrig.SimDragon.Quirk;
import com.pactorratt.alpha.testrig.SimPtc2.Fault;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The P4dragon driver with a simulated modem. What is only guessed about the modem is listed in {@link SimDragon}. */
@Execution(ExecutionMode.CONCURRENT)
class DragonDriverTest {

    private static final String FILES = "modems/P4dragon/";
    private static final String RESTORE_FILE = FILES + "settings-backup-restore";
    private static final Fec NORMAL = Fec.pactor1(100, 2);

    @TempDir
    Path folder;
    private final SimAir[] air = SimAir.pair();
    private final SimDragon modem = new SimDragon(air[0]);
    private final DragonModem type = new DragonModem();
    private final OptionValues options = new OptionValues();
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private final List<ModemDriver> drivers = new ArrayList<>();
    /** What the driver writes for whoever reads the log. */
    private final List<String> noted = new CopyOnWriteArrayList<>();
    private ModemDriver driver;

    @AfterEach
    void nothingWasDoneThatMustNotBe() {
        drivers.forEach(d -> d.close(false));
        assertEquals(List.of(), modem.inside.wrong);
    }

    private ModemDriver driver(ByteLink to, Path folder) {
        DebugLog log = new DebugLog(folder);
        log.copyTo(noted::add);
        ModemDriver made = type.driver(new DriverContext(log, folder, () -> to, null, note -> {
        }));
        drivers.add(made);
        return made;
    }

    private OpenResult open() throws InterruptedException {
        driver = driver(modem, folder);
        return driver.open(OwnCalls.onlyPactor("n0aaa"), options, prompts, heard);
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

    /** All that is asked at the prompt: 65 settings and the version, which it has in two ways. */
    private static final int ASKED = 67;

    @Test
    void doesEverythingAtThePromptBeforeHostmode() throws Exception {
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("DR-7800 2.40.00", "N0AAA"), open());
        assertTrue(modem.inside.isInHostmode());
        assertEquals(List.of("", "LISTEN", "LISTEN 0", "LISTEN", "LOCK", "VERSION ##", "VERSION #", "PTCCOMP"),
                modem.typed.subList(0, 8));
        // Only what isn't right already, and each is looked at afterwards. There are no levels of the user's.
        assertEquals(List.of("MYCALL N0AAA", "MYCALL", "CMSG 0", "CMSG", "", "PMONITOR STOP", "JHOST4"),
                modem.typed.subList(1 + 3 + 1 + ASKED, modem.typed.size()));
        // Nothing is left to do in Hostmode, but to make sure of the callsign.
        assertEquals(List.of("I"), sent());
        assertEquals("""
                LISTEN = 0
                MYCALL = N0AAA
                CMSG = 0
                """, saved());
        assertEquals(List.of(), prompts.said);
        assertEquals(15, type.modemsOwn(DragonModem.PSK_LEVEL));
        assertEquals(200, type.modemsOwn(DragonModem.FSK_LEVEL));
        assertEquals(44, type.noAnswerSeconds());

        modem.typed.clear();
        driver.close(false);
        assertEquals(List.of("JHOST0"), sent());
        assertFalse(modem.inside.isInHostmode());
        assertFalse(modem.isOpen());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // What the driver could have changed is looked at, then only what isn't right is set.
        assertEquals(List.of("", "PTCCOMP", "MYCALL", "MYLEVEL", "PSKAMPL", "FSKAMPL", "LISTEN", "BOX", "REMOTE", "LOCK",
                "CMSG", "PDUPLEX", "HCR", "STATUS", "MYCALL N0CALL", "MYCALL", "CMSG 1", "CMSG", "LISTEN 1", "LISTEN"), modem.typed);
        assertFalse(driver.isOpen());
        driver.close(true);
    }

    private String saved() throws IOException {
        return Files.readString(folder.resolve(RESTORE_FILE)).split("\\[CHANGED BY PACTORRATT]\r\n")[1].replace("\r\n", "\n");
    }

    @Test
    void whatItChangesGoesBack() throws Exception {
        for (String setting : List.of("LOCK", "BOX", "REMOTE", "HCR", "PDUPLEX")) {
            modem.set(setting, "1");
        }
        options.set(DragonModem.PSK_LEVEL, 140);
        options.set(DragonModem.FSK_LEVEL, 9000);
        options.set(DragonModem.HIGHEST_LEVEL, "Pactor-I");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        // The lock before the others, or they wouldn't do anything. It doesn't keep Listen out.
        assertEquals(List.of("LISTEN 0", "LOCK 0", "MYCALL N0AAA", "MYLEVEL 1", "PSKAMPL 140", "FSKAMPL 9000", "BOX 0",
                "REMOTE 0", "CMSG 0", "PDUPLEX 0", "HCR 0"), modem.typed.stream().filter(DragonDriverTest::isChange).toList());
        assertEquals("140", modem.get("PSKAMPL"));
        assertEquals("0", modem.get("REMOTE"));
        assertEquals(List.of(), prompts.said);
        // The settings window goes on showing the modem's own.
        assertEquals(15, type.modemsOwn(DragonModem.PSK_LEVEL));

        sent();
        driver.setListen(true);
        assertEquals(List.of("%L 1"), sent());
        driver.setListen(false);
        assertTrue(saved().contains("LISTEN = 0"), saved());
        modem.typed.clear();
        driver.close(true);
        // Last, because it would keep the others out.
        assertEquals("LOCK 1", modem.typed.stream().filter(DragonDriverTest::isChange).toList().getLast());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    private static boolean isChange(String typed) {
        return typed.matches("[A-Z]+ .*") && !typed.startsWith("VERSION") && !typed.startsWith("PMONITOR");
    }

    /** The program ended without closing: the modem is in Hostmode, and has our values as its own. */
    @Test
    void afterACrashTheNextConnectKnowsTheModemsOwnValues() throws Exception {
        options.set(DragonModem.PSK_LEVEL, 140);
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        assertEquals("140", modem.get("PSKAMPL"));
        assertTrue(modem.inside.isInHostmode());

        // The user has cleared their own level meanwhile, so the modem gets its own back.
        options.set(DragonModem.PSK_LEVEL, null);
        modem.commands.clear();
        modem.typed.clear();
        assertTrue(open().connected());
        assertEquals(List.of("JHOST0", "I"), sent());
        assertEquals(List.of("PSKAMPL 15"), modem.typed.stream().filter(DragonDriverTest::isChange).toList());
        assertEquals(15, type.modemsOwn(DragonModem.PSK_LEVEL));
        assertEquals("""
                MYCALL = N0AAA
                LISTEN = 0
                CMSG = 0
                """, saved());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** At the prompt, what is typed could go out, so that has to end first. */
    @Test
    void aModemThatIsSendingInHostmodeIsStoppedFirst() throws Exception {
        modem.inside.inHostmode().startFec();
        assertTrue(open().connected());
        assertEquals(List.of("#DD", "JHOST0", "I"), sent());
        assertFalse(modem.inside.onTheAir());
    }

    @Test
    void aModemThatWasJustSwitchedOn() throws Exception {
        modem.inside.fresh();
        assertTrue(open().connected());
        assertEquals("JHOST4", modem.typed.getLast());
    }

    /** As a new modem has it: a line feed after each line at the prompt. The connect text has none of its own. */
    @Test
    void theConnectTextOfAModemWithLineFeeds() throws Exception {
        assertEquals("1", modem.get("LFIGNORE"));
        assertTrue(open().connected());
        assertEquals("Hello from the test##call later", parameters().backups().getFirst().values().get("CTEXT"));
        driver.close(false);
        modem.set("LFIGNORE", "0");
        assertTrue(open().connected());
        assertEquals("Hello from the test##call later", parameters().backups().getFirst().values().get("CTEXT"));
    }

    // ---- which modem it is

    @Test
    void eachOfTheThreeModels() throws Exception {
        for (Map.Entry<String, String> model : Map.of("H", "DR-7800", "I", "DR-7400", "K", "DR-7000").entrySet()) {
            modem.model(model.getKey());
            assertEquals(OpenResult.connected(model.getValue() + " 2.40.00", "N0AAA"), open());
            driver.close(false);
            // They share a folder, and the backup says which one it was.
            assertEquals(model.getValue() + " 2.40.00, N0CALL", parameters().backups().getFirst().modem());
        }
        assertEquals(List.of(), prompts.said);
    }

    /** Then VERSION # says that it is a PTC-II. */
    @Test
    void theSecondCompatibilityMode() throws Exception {
        modem.set("PTCCOMP", "2");
        assertEquals(OpenResult.connected("DR-7800 2.40.00", "N0AAA"), open());
        assertEquals("2", modem.get("PTCCOMP"));
        driver.close(false);
        assertEquals("2", modem.get("PTCCOMP"));

        // A firmware that doesn't know VERSION ## can still be told by its compatibility mode.
        modem.with(Quirk.NO_OWN_VERSION);
        assertEquals(OpenResult.connected("P4dragon 4.0", "N0AAA"), open());
        assertEquals(List.of(), prompts.said);
        assertEquals("P4dragon 4.0, N0CALL", parameters().backups().getFirst().modem());
    }

    @Test
    void anOlderFirmwareWithoutItsOwnVersion() throws Exception {
        modem.with(Quirk.NO_OWN_VERSION).model("I");
        assertEquals(OpenResult.connected("DR-7400 4.0", "N0AAA"), open());
        assertEquals(List.of(), prompts.said);
    }

    /** It has a driver of its own. */
    @Test
    void theOtherModelIsNamed() throws Exception {
        Map.of("A", "PTC-II", "C", "PTC-IIe", "B", "PTC-IIpro", "D", "PTC-IIex", "E", "PTC-IIusb", "L", "PTC-IIIusb")
                .forEach((letter, name) -> {
                    modem.otherModem(letter);
                    try {
                        OpenResult result = open();
                        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
                        assertEquals("This is a " + name + ". Pick SCS " + name + " under Settings → Modem, then connect.",
                                result.message());
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                });
        assertEquals(List.of(), prompts.said);
        assertFalse(modem.inside.isInHostmode());
        assertEquals(Set.of("LISTEN 0", "LISTEN 1"), Set.copyOf(changes()));
        assertFalse(Files.exists(folder.resolve(FILES + "settings-backup.1")));
    }

    /** The question comes before anything is changed, but for Listen, which is on again afterwards. */
    @Test
    void anotherModelIsAskedAbout() throws Exception {
        modem.otherModem("F");
        assertEquals(OpenResult.Outcome.CANCELLED, open().outcome());
        assertEquals(1, prompts.said.size());
        assertFalse(modem.inside.isInHostmode());
        assertEquals(List.of("LISTEN 0", "LISTEN 1"), changes());
        driver = driver(modem, folder);
        assertEquals(OpenResult.connected("PTC-IInet 4.0", "N0AAA"),
                driver.open(OwnCalls.onlyPactor("N0AAA"), options, new RecordingPrompts(true), heard));
    }

    /** As the test rig has it: a PTC-II that only says it is a DR-7800, and knows none of the P4dragon's own commands. */
    @Test
    void theOneOfTheTestRig() throws Exception {
        SimPtc2 plain = new SimPtc2(air[1]).atRealSpeed().model("H");
        Map<String, String> own = plain.settings();
        driver = driver(plain, folder);
        assertEquals(OpenResult.connected("DR-7800 4.0", "N0AAA"), driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard));
        assertEquals(List.of(), prompts.said);
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 1);
        driver.close(false);
        assertEquals(own, plain.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- the compatibility mode and the highest level

    private List<String> changes() {
        List<String> changes = modem.typed.stream().filter(DragonDriverTest::isChange).toList();
        modem.typed.clear();
        return changes;
    }

    @Test
    void aModemInItsNativeModeGetsTheCompatibleOneForAsLongAsItIsConnected() throws Exception {
        modem.set("PTCCOMP", "0");
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("DR-7800 2.40.00", "N0AAA"), open());
        assertEquals("1", modem.get("PTCCOMP"));
        // Before all the others, but Listen.
        assertEquals(List.of("LISTEN 0", "PTCCOMP 1"), changes().subList(0, 2));
        driver.close(false);
        List<String> changes = changes();
        assertEquals(List.of("PTCCOMP 0", "LISTEN 1"), changes.subList(changes.size() - 2, changes.size()));
        assertEquals(own, modem.settings());
    }

    /** In its compatibility mode the modem makes a 4 of it. */
    @Test
    void pactorThreeAsTheHighestLevel() throws Exception {
        options.set(DragonModem.HIGHEST_LEVEL, "Pactor-III");
        for (String mode : List.of("1", "2", "0")) {
            modem.set("PTCCOMP", mode);
            modem.typed.clear();
            Map<String, String> own = modem.settings();
            assertTrue(open().connected());
            assertEquals("3", modem.get("MYLEVEL"));
            assertEquals(mode.equals("0") ? "1" : mode, modem.get("PTCCOMP"));
            String during = mode.equals("0") ? "1" : mode;
            List<String> changes = changes();
            assertEquals(List.of("PTCCOMP 0", "MYLEVEL 3", "PTCCOMP " + during),
                    changes.subList(changes.indexOf("PTCCOMP 0"), changes.indexOf("MYLEVEL 3") + 2));
            driver.close(false);
            assertEquals(own, modem.settings());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
        assertEquals(List.of(), prompts.said);
    }

    /** Someone set it with the compatibility mode off. */
    @Test
    void theModemsOwnThreeGoesBackAsAThree() throws Exception {
        for (String mode : List.of("1", "2", "0")) {
            modem.set("PTCCOMP", mode);
            modem.set("MYLEVEL", "3");
            Map<String, String> own = modem.settings();
            assertTrue(open().connected());
            assertEquals("4", modem.get("MYLEVEL"));
            assertEquals("3", parameters().backups().getFirst().values().get("MYLEVEL"));
            assertEquals(mode, parameters().backups().getFirst().values().get("PTCCOMP"));
            driver.close(false);
            assertEquals(own, modem.settings());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
        assertEquals(List.of(), prompts.said);
    }

    @Test
    void theUserIsToldWhenTheLevelIsAnother() throws Exception {
        modem.with(Quirk.LEVEL_GOES_UP);
        options.set(DragonModem.HIGHEST_LEVEL, "Pactor-III");
        assertTrue(open().connected());
        assertEquals(List.of("You chose Pactor-III as the highest Pactor level, but the P4dragon stays at Pactor-4.\n"
                + "A link can go up to that if the other station can."), prompts.warnings);
        driver.close(false);
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));

        prompts.warnings.clear();
        modem.set("MYLEVEL", "2");
        modem.inside.refused.add("MYLEVEL");
        options.set(DragonModem.HIGHEST_LEVEL, null);
        assertTrue(open().connected());
        assertEquals(List.of("You chose Pactor-4 as the highest Pactor level, but the P4dragon stays at Pactor-II.\n"
                + "A link won't go higher than that."), prompts.warnings);
    }

    /** The manual doesn't say what a modem shows in that mode. If a 4 looks like a 3 there, nothing may go wrong. */
    @Test
    void aModemThatShowsItsFourAsAThree() throws Exception {
        modem.with(Quirk.FOUR_SHOWN_AS_THREE);
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("4", modem.get("MYLEVEL"));
        assertEquals("4", parameters().backups().getFirst().values().get("MYLEVEL"));
        driver.close(false);
        assertEquals(own, modem.settings());

        for (String level : List.of("Pactor-I", "Pactor-III")) {
            options.set(DragonModem.HIGHEST_LEVEL, level);
            assertTrue(open().connected());
            assertEquals(level.equals("Pactor-I") ? "1" : "3", modem.get("MYLEVEL"));
            driver.close(false);
            assertEquals(own, modem.settings());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
        assertEquals(List.of(), prompts.said);
    }

    /** Does it at the n-th line typed after the settings were read. @return false when there weren't that many */
    private boolean atLine(int n, Runnable what) {
        int[] seen = {-1};
        boolean[] read = {false};
        boolean[] done = {false};
        modem.atEachLine = typed -> {
            boolean counts = typed.startsWith("LISTEN") || typed.equals("SERBAUD") || read[0];
            read[0] |= typed.equals("SERBAUD");
            if (counts) {
                seen[0]++;
            }
            if (counts && seen[0] == n && !done[0]) {
                done[0] = true;
                what.run();
            }
        };
        try {
            open();
        } catch (InterruptedException e) {
            // As it should be.
        }
        modem.atEachLine = typed -> {
        };
        return done[0];
    }

    private void somethingToSet(String mode, String ownLevel, String wantedLevel) throws IOException {
        modem.set("PTCCOMP", mode);
        modem.set("MYLEVEL", ownLevel);
        options.set(DragonModem.HIGHEST_LEVEL, wantedLevel);
        init("TXDELAY = 9", "TONES = 5");
    }

    /** Wherever the user cancels, the modem has its own settings again, and in the mode it was in. */
    @Test
    void cancellingAtAnyStepPutsEverythingBack() throws Exception {
        for (List<String> way : List.of(List.of("1", "4", "Pactor-III"), List.of("2", "3", "Pactor-4"),
                List.of("0", "3", "Pactor-III"))) {
            somethingToSet(way.get(0), way.get(1), way.get(2));
            Map<String, String> own = modem.settings();
            int n = 1;
            for (; atLine(n, () -> Thread.currentThread().interrupt()); n++) {
                driver.close(false);
                assertEquals(own, modem.settings(), way + ", line " + n);
                assertFalse(modem.inside.isInHostmode());
                assertFalse(Files.exists(folder.resolve(RESTORE_FILE)), way + ", line " + n);
            }
            assertTrue(n > 20, "only " + n);
            driver.close(false);
        }
    }

    /** Wherever the program ends, the next connect knows the modem's own settings and puts them back. */
    @Test
    void endingAtAnyStepIsPutRightByTheNextConnect() throws Exception {
        for (List<String> way : List.of(List.of("1", "4", "Pactor-III"), List.of("2", "3", "Pactor-4"))) {
            somethingToSet(way.get(0), way.get(1), way.get(2));
            Map<String, String> own = modem.settings();
            int n = 1;
            for (; atLine(n, modem::close); n++) {
                driver.close(false);
                try (SettingsVisit visit = visit()) {
                    assertEquals("DR-7800 2.40.00, N0CALL", visit.modem(), way + ", line " + n);
                    assertEquals(own, modem.settings(), way + ", line " + n);
                }
                assertFalse(Files.exists(folder.resolve(RESTORE_FILE)), way + ", line " + n);
            }
            assertTrue(n > 20, "only " + n);
            driver.close(false);
        }
    }

    /** The user closes the program while it shows a message, and the modem still has what a crash left on it. */
    @Test
    void cancellingTheConnectAfterACrashPutsEverythingBack() throws Exception {
        options.set(DragonModem.PSK_LEVEL, 140);
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        init("NONSENSE = 1");
        ModemPrompts closing = (ModemPrompts) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ModemPrompts.class}, (self, method, args) -> {
                    throw new InterruptedException(method.getName());
                });
        driver = driver(modem, folder);
        assertEquals("warn", assertThrows(InterruptedException.class,
                () -> driver.open(OwnCalls.onlyPactor("N0AAA"), options, closing, heard)).getMessage());
        assertEquals(own, modem.settings());
        assertFalse(modem.inside.isInHostmode());
        assertFalse(modem.isOpen());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- what a P4dragon may not have

    /** Its manual has none of these. A real one still did in 2020. */
    @Test
    void settingsTheModemDoesNotHaveAreLeftOut() throws Exception {
        List<String> gone = List.of("BOX", "REMOTE", "LOCK", "HCR", "MYSELC", "APOWER", "CYCLE", "CWSPEED", "CWWEIGHT", "CWMONI",
                "AQRG", "PHASE", "MAXUP", "MAXDOWN", "MAXTRY", "MAXSUM", "RLE", "UMLAUTS", "ARX", "ACHECK", "BC", "ADDLF",
                "BMSG", "SQUELCH", "USOS", "NUL", "LIN", "BELL", "CHOBELL", "MAIL", "NAVTEX", "TNC", "SERBAUD", "PMONITOR STOP");
        modem.lacks(gone);
        Map<String, String> own = modem.settings();
        long started = System.nanoTime();
        assertTrue(open().connected());
        assertTrue(System.nanoTime() - started < 10_000_000_000L, "it took too long");
        // Each is asked for once.
        assertEquals(1, modem.typed.stream().filter("BOX"::equals).count());
        assertEquals(List.of(), prompts.said);
        Map<String, String> backup = parameters().backups().getFirst().values();
        gone.forEach(name -> assertFalse(backup.containsKey(name), name));
        assertEquals(65 - 33, backup.size());
        assertTrue(noted.stream().anyMatch(line -> line.startsWith("This modem doesn't show these, so they are left alone: ")
                && line.contains("BOX, REMOTE, LOCK")), noted.toString());
        driver.setListen(true);
        assertEquals("0", modem.get("CMSG"));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** One that gives an answer nobody understands is asked again, and then left out too. */
    @Test
    void anAnswerNobodyUnderstands() throws Exception {
        modem.inside.shows("CYCLE", "\r*** AUTOMATIC\r");
        assertTrue(open().connected());
        assertEquals(3, modem.typed.stream().filter("CYCLE"::equals).count());
        assertEquals(List.of(), prompts.said);
        assertFalse(parameters().backups().getFirst().values().containsKey("CYCLE"));
    }

    /** What the user wants for one isn't dropped in silence. */
    @Test
    void anInitLineForASettingItDoesNotHave() throws Exception {
        modem.lacks(List.of("ANOTCH"));
        init("ANOTCH = 0", "TXDELAY = 4");
        assertTrue(open().connected());
        assertEquals("4", modem.get("TXDELAY"));
        assertTrue(prompts.warnings.getFirst().contains("ANOTCH = 0: this P4dragon doesn't show that it has this one."),
                prompts.warnings.toString());
    }

    /** A new modem has no callsign, only a placeholder. */
    @Test
    void aModemWithoutACallsignOfItsOwn() throws Exception {
        modem.set("MYCALL", "*SCSPTC*");
        assertEquals("N0AAA", open().callsign());
        driver.close(false);
        assertEquals("*SCSPTC*", modem.get("MYCALL"));

        // If it doesn't take that back, that is no reason to try again at each connect.
        modem.atEachLine = typed -> {
            if (typed.equals("MYCALL *SCSPTC*")) {
                modem.inside.refused.add("MYCALL");
            }
        };
        assertTrue(open().connected());
        driver.close(false);
        assertEquals("N0AAA", modem.get("MYCALL"));
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** It forgets what isn't saved. */
    @Test
    void aModemThatWasSwitchedOffAfterACrash() throws Exception {
        init("TXDELAY = 9");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("9", modem.get("TXDELAY"));
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);

        SimDragon again = modem.switchedOffAndOn(air[0]);
        assertEquals(own, again.settings());
        driver = driver(again, folder);
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options, prompts, heard).connected());
        assertEquals("9", again.get("TXDELAY"));
        assertEquals(own.get("TXDELAY"), parameters().backups().getFirst().values().get("TXDELAY"));
        driver.close(false);
        assertEquals(own, again.settings());
        assertEquals(List.of(), again.inside.wrong);
    }

    // ---- the modem's own settings, the init file and backups

    private void init(String... lines) throws IOException {
        Files.createDirectories(folder.resolve(FILES));
        Files.writeString(folder.resolve(FILES + "init.ini"), "[INIT]\n" + String.join("\n", lines) + "\n");
    }

    private ModemParameters parameters() {
        return type.parameters(folder, options);
    }

    private ModemParameter parameter(String key) {
        return parameters().all().stream().filter(parameter -> parameter.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void theInitFileIsSetBeforeHostmodeAndGoesBack() throws Exception {
        init("TXDELAY = 04", "CWID = 4 4", "TONES = 4", "MAXERR = 100", "ANOTCH = 0", "BRIGHTN = 5", "CONINTEGRITY = 1");
        Map<String, String> own = modem.settings();
        assertNotEquals("4", own.get("TXDELAY"));
        assertTrue(open().connected());
        assertEquals(List.of(), prompts.said);
        // What is right already isn't touched, and nothing about it goes through Hostmode.
        assertEquals(List.of("LISTEN 0", "MYCALL N0AAA", "TXDELAY 4", "CONINTEGRITY 1", "ANOTCH 0", "CMSG 0", "CWID 4 4",
                "MAXERR 100", "BRIGHTN 5"), changes());
        assertEquals(List.of("I"), sent());
        assertEquals("4", modem.get("TXDELAY"));
        assertEquals("4  4", modem.get("CWID"));
        assertEquals(125, type.noAnswerSeconds());
        // The window shows what the modem itself has.
        assertEquals(own.get("TXDELAY"), parameters().modems(parameter("TXDELAY")));
        assertEquals("4", parameters().chosen(parameter("TXDELAY")));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** A locked modem takes no changes. */
    @Test
    void theInitFileOnALockedModem() throws Exception {
        modem.set("LOCK", "1");
        init("TXDELAY = 4");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("4", modem.get("TXDELAY"));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** It doesn't even show its settings, so it is open while they are read. */
    @Test
    void aLockedModemIsReadAndLockedAgain() throws Exception {
        modem.set("LOCK", "1");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("N0AAA", modem.get("MYCALL"));
        assertEquals("0", modem.get("LOCK"));
        String backup = Files.readString(folder.resolve(FILES + "settings-backup.1"));
        assertTrue(backup.contains("LOCK = 1") && backup.contains("TXDELAY = " + own.get("TXDELAY")), backup);
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));

        // A crash, then someone locks it, and the next connect is cut short while it reads the settings.
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        heard.events.clear();
        modem.set("LOCK", "1");
        AtomicBoolean cancelled = new AtomicBoolean();
        modem.addByteListener((transmit, data, offset, length) -> {
            if (transmit && new String(data, StandardCharsets.ISO_8859_1).equals("SPACE\r")
                    && cancelled.compareAndSet(false, true)) {
                Thread.currentThread().interrupt();
            }
        });
        assertThrows(InterruptedException.class, this::open);
        assertFalse(modem.isOpen());
        assertEquals("1", modem.get("LOCK"));
        assertEquals("N0AAA", modem.get("MYCALL"));

        // What the crash left behind is still known.
        assertTrue(open().connected());
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    @Test
    void whatTheModemDoesNotTakeIsNamed() throws Exception {
        modem.inside.refused.add("TXDELAY");
        init("TXDELAY = 4", "CSDELAY = 9", "MARK = 5000", "LOCK = 1");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        assertEquals("9", modem.get("CSDELAY"));
        assertEquals(1, prompts.warnings.size());
        String said = prompts.warnings.getFirst();
        assertTrue(said.contains("TXDELAY = 4: the P4dragon didn't take it, and has " + own.get("TXDELAY")), said);
        assertTrue(said.contains("MARK = 5000: must be 300 to 2700."), said);
        assertTrue(said.contains("LOCK = 1: PactorRATT has no setting with that name."), said);
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    @Test
    void afterACrashAnInitValueGoesBackToo() throws Exception {
        init("TXDELAY = 4", "CSDELAY = 9");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        modem.close();
        await("the loss", () -> heard.only("lost").size() == 1);
        driver.close(false);
        assertEquals("4", modem.get("TXDELAY"));

        init("CSDELAY = 9");
        assertTrue(open().connected());
        assertEquals(own.get("TXDELAY"), modem.get("TXDELAY"));
        assertEquals("9", modem.get("CSDELAY"));
        // Its own, not what the crash had left on it.
        for (SettingsBackup backup : parameters().backups()) {
            assertEquals(own.get("TXDELAY"), backup.values().get("TXDELAY"));
            assertEquals(own.get("CSDELAY"), backup.values().get("CSDELAY"));
            assertEquals("N0CALL", backup.values().get("MYCALL"));
        }
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** The commands themselves don't say what they change. */
    @Test
    void whatAMacroChangedGoesBackToo() throws Exception {
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.macroCommand("#MAXUP 9");
        driver.sendTyped(List.of("#TXDELAY 9"));
        assertEquals("9", modem.get("MAXUP"));
        assertEquals("9", modem.get("TXDELAY"));
        driver.sendTyped(List.of("#CWID 2 4"));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // The proof that these work in Hostmode, for whoever reads the log.
        assertTrue(noted.contains("After Hostmode, TXDELAY is 9, and was " + own.get("TXDELAY") + " before"), noted.toString());
        assertTrue(noted.contains("After Hostmode, MYCALL is N0AAA, as it was set"), noted.toString());
    }

    @Test
    void aBackupAtEveryConnect() throws Exception {
        for (int i = 1; i <= 6; i++) {
            modem.set("TXDELAY", String.valueOf(i));
            assertTrue(open().connected());
            driver.close(false);
        }
        List<SettingsBackup> backups = parameters().backups();
        assertEquals(List.of("6", "5", "4", "3", "2"), backups.stream().map(b -> b.values().get("TXDELAY")).toList());
        Map<String, String> newest = backups.getFirst().values();
        // All but the version, which isn't a setting.
        assertEquals(ASKED - 2, newest.size());
        assertEquals("Hello from the test##call later", newest.get("CTEXT"));
        assertTrue(newest.get("NAVTEX").contains("DISABLED"));
        assertEquals("DR-7800 2.40.00, N0CALL", backups.getFirst().modem());
    }

    /** Nobody has seen yet whether a P4dragon takes them in Hostmode, where it doesn't say so. */
    @Test
    void aChangeWhileConnectedCountsFromTheNextConnect() throws Exception {
        assertTrue(open().connected());
        sent();
        assertFalse(driver.setParameter("TXDELAY", "9"));
        assertFalse(driver.setParameter("PSKAMPL", "200"));
        assertEquals(List.of(), sent());
    }

    // ---- restoring a backup

    private SettingsVisit visit() throws Exception {
        return type.visitSettings(new DriverContext(new DebugLog(folder), folder, () -> modem, null, note -> {
        }), options, prompts);
    }

    @Test
    void afterAResetTheBackupGoesBack() throws Exception {
        modem.set("LOCK", "1");
        // Which can only be set with the compatibility mode off.
        modem.set("MYLEVEL", "3");
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.close(false);

        Map.of("MYCALL", "SCSPTC", "TXDELAY", "4", "CWID", "2  4", "CTEXT", "P4dragon System", "LOCK", "0", "MYLEVEL", "4",
                "SERBAUD", "9600 BD").forEach(modem::set);
        Map<String, String> reset = modem.settings();
        modem.keepsWhatItHas();
        modem.typed.clear();
        modem.commands.clear();
        try (SettingsVisit visit = visit()) {
            assertEquals("DR-7800 2.40.00, SCSPTC", visit.modem());
            SettingsBackup before = parameters().backups().getFirst();
            List<Difference> found = visit.differences(before);
            // Not the speed of the port, which must stay as it is.
            assertEquals(Set.of("MYCALL", "TXDELAY", "CWID", "CTEXT", "LOCK", "MYLEVEL"),
                    found.stream().map(Difference::key).collect(Collectors.toSet()));
            assertEquals(reset, modem.settings());
            assertEquals(List.of(), visit.restore(found));
            assertEquals(own.get("CTEXT"), modem.get("CTEXT"));
            assertEquals("3", modem.get("MYLEVEL"));
            assertEquals(List.of(), visit.differences(before));
            // What it had before that isn't lost.
            assertEquals("SCSPTC", parameters().backups().getFirst().values().get("MYCALL"));
        }
        own.put("SERBAUD", "9600 BD");
        assertEquals(own, modem.settings());
        // It would forget them otherwise.
        assertEquals("SAP", modem.typed.getLast());
        assertEquals(own, modem.switchedOffAndOn(air[0]).settings());
        assertFalse(modem.inside.isInHostmode());
        assertFalse(modem.isOpen());
        // All of it at the prompt.
        assertEquals(List.of(), modem.commands);
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // The lock last, or it would keep the others out.
        assertEquals("LOCK 1", modem.typed.stream().filter(typed -> isChange(typed) && !typed.contains("#")).toList().getLast());
    }

    @Test
    void onlyWhatWasChosenIsRestored() throws Exception {
        assertTrue(open().connected());
        driver.close(false);
        String own = modem.get("TXDELAY");
        modem.set("TXDELAY", "20");
        modem.set("CSDELAY", "20");
        modem.set("MAXUP", "20");
        modem.inside.refused.add("MAXUP");
        try (SettingsVisit visit = visit()) {
            List<Difference> found = visit.differences(parameters().backups().getFirst());
            assertEquals(3, found.size());
            List<Difference> failed = visit.restore(found.stream().filter(d -> !d.key().equals("CSDELAY")).toList());
            assertEquals(List.of("MAXUP"), failed.stream().map(Difference::key).toList());
            assertEquals(List.of("CSDELAY", "MAXUP"), visit.differences(parameters().backups().get(1)).stream()
                    .map(Difference::key).sorted().toList());
        }
        assertEquals(own, modem.get("TXDELAY"));
        assertEquals("20", modem.get("CSDELAY"));
    }

    @Test
    void aBackupIsOnlyForTheSameKindOfModem() throws Exception {
        modem.otherModem("A");
        assertTrue(assertThrows(IOException.class, this::visit).getMessage().startsWith("This is a PTC-II."));
        assertFalse(modem.isOpen());
        assertEquals(List.of("LISTEN 0", "LISTEN 1"), changes());
    }

    /** A real one did, right behind an answer, and that connect failed. */
    @Test
    void aModemThatReportsItsStatusInBetween() throws Exception {
        modem.inside.reportsStatus();
        Map<String, String> own = modem.settings();
        assertEquals(OpenResult.connected("DR-7800 2.40.00", "N0AAA"), open());
        assertEquals(15, type.modemsOwn(DragonModem.PSK_LEVEL));
        driver.close(false);
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    /** The manual doesn't tie any level to one, and the simulated modem says that it has none. */
    @Test
    void aMissingLicenseHoldsNothingBack() throws Exception {
        assertTrue(open().connected());
        assertEquals("4", modem.get("MYLEVEL"));
        assertEquals(List.of("Normal"), driver.fec().modes().stream().map(FecMode::name).toList());
        assertTrue(driver.fec().custom().contains(new Fec(3, 6, Cycle.LONG, 5)));
        assertTrue(driver.fec().custom().contains(new Fec(4, 10, Cycle.SHORT, 5)));
        assertEquals(List.of(), prompts.said);
    }

    // ---- connecting when it can't

    @Test
    void noModem() throws Exception {
        modem.inside.switchOff();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().startsWith("No answer from a P4dragon"), result.message());
        assertTrue(result.message().contains("829440 baud"), result.message());
        assertFalse(driver.isOpen());
    }

    @Test
    void aModemInAnotherMenuIsLeftAlone() throws Exception {
        modem.inside.elsewhere();
        OpenResult result = open();
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("not with the P4dragon's prompt"), result.message());
        assertEquals(List.of("", "", ""), modem.typed);
    }

    /** Nothing may be typed where it could go to another station, not even a return. */
    @Test
    void aModemThatIsOnTheAirAtItsPromptIsLeftAlone() throws Exception {
        modem.inside.startFec();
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
        await("the call", modem.inside::onTheAir);
        assertEquals("calling", driver.linkState().modeName());
        assertEquals("The P4dragon is still busy.",
                assertThrows(IOException.class, () -> driver.call("N0YYY", false)).getMessage());
        assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        sent();
        driver.close(false);
        assertEquals(List.of("#DD", "JHOST0"), sent());
        assertFalse(modem.inside.onTheAir());
        assertEquals(own, modem.settings());
    }

    @Test
    void aCallsignTheModemWouldCutOff() throws Exception {
        driver = driver(modem, folder);
        assertEquals(OpenResult.Outcome.FAILED, driver.open(OwnCalls.onlyPactor("N0AAA/MOBILE"), options, prompts, heard).outcome());
        assertEquals(List.of(), modem.typed);
        assertTrue(open().connected());
        assertThrows(IOException.class, () -> driver.call("N0AAA/MOBILE", false));
        assertThrows(IOException.class, () -> driver.call("N0AAA,3582.6", false));
    }

    @Test
    void audioLevelsOutOfRangeAreCaughtBeforeConnecting() {
        options.set(DragonModem.PORT.port, "COM13");
        assertNull(type.notReady(options));
        options.set(DragonModem.PSK_LEVEL, 9001);
        assertTrue(type.notReady(options).startsWith("PSK audio level (mV) must be 10 to 9000"));
        options.set(DragonModem.PSK_LEVEL, 9000);
        options.set(DragonModem.FSK_LEVEL, 9);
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
            assertFalse(modem.inside.isInHostmode());
            assertFalse(modem.isOpen());
            assertEquals(own, modem.settings());
            assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        }
    }

    @Test
    void aModemThatStopsAnswering() throws Exception {
        assertTrue(open().connected());
        modem.inside.switchOff();
        await("the loss", () -> heard.only("lost").size() == 1);
        assertFalse(driver.isOpen());
        assertThrows(IOException.class, () -> driver.sendText("no"));
        assertTrue(Files.exists(folder.resolve(RESTORE_FILE)));
    }

    // ---- what is only sure of a PTC-II

    /** Newer firmware is said to give a line of its own log instead of the list of channels. */
    @Test
    void theModemsOwnLogInBetween() throws Exception {
        modem.logLines.add("first");
        assertTrue(open().connected());
        for (int i = 0; i < 5; i++) {
            modem.logLines.add("line " + i);
        }
        await("the log", modem.logLines::isEmpty);
        driver.setListen(true);
        air[1].send("FEC\tN0BBB\t*\t4351");
        await("the text", () -> text(heard).equals("CQ"));
        assertEquals(List.of(), heard.only("lost"));
        assertTrue(noted.contains("The modem's own log: line 4"), noted.toString());
    }

    @Test
    void aModemThatLeavesHostmodeWithoutAnAnswer() throws Exception {
        modem.with(Quirk.SILENT_EXIT);
        Map<String, String> own = modem.settings();
        assertTrue(open().connected());
        driver.close(false);
        assertFalse(modem.inside.isInHostmode());
        assertEquals(own, modem.settings());
        assertFalse(Files.exists(folder.resolve(RESTORE_FILE)));
        // Also one that another program left there.
        modem.inside.inHostmode();
        assertTrue(open().connected());
    }

    /** The manual only has D twice for it. */
    @Test
    void aModemThatDoesNotKnowTheOtherWayToStop() throws Exception {
        modem.with(Quirk.DEAF_TO_DD);
        SimDragon theirModem = new SimDragon(air[1]);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), options, prompts, theirs).connected());
        assertTrue(open().connected());
        driver.call("N0BBB", false);
        await("the link", () -> heard.only("up").size() == 1);
        sent();
        List<String> told = new ArrayList<>();
        assertTrue(driver.abort(AbortWhat.LINK, progress(told)));
        assertEquals(List.of("attempted", "retrying", "attempted"), told);
        assertEquals(List.of("#DD", "D", "D"), sent());
        assertFalse(modem.inside.onTheAir());
    }

    @Test
    void theCallsignIsMadeSureOfInHostmode() throws Exception {
        modem.with(Quirk.CALLSIGN_OF_ITS_OWN);
        assertEquals("N0AAA", open().callsign());
        assertEquals(List.of("I", "I N0AAA", "I"), sent());
        driver.close(false);
        // Without a callsign in the program, the modem's own is used.
        modem.set("MYCALL", "N0CALL");
        sent();
        driver = driver(modem, folder);
        assertEquals("N0AAA", driver.open(OwnCalls.onlyPactor(""), options, prompts, heard).callsign());
        assertEquals(List.of("I"), sent());
        assertEquals("N0CALL", modem.get("MYCALL"));
    }

    /** The manual says that its setting tells which channel is Pactor's. */
    @Test
    void theChannelForPactorComesFromTheSetting() throws Exception {
        modem.with(Quirk.NO_BYTE_COUNT);
        assertTrue(open().connected());
        assertTrue(noted.stream().anyMatch(line -> line.startsWith("Channel 31 is taken for Pactor's")), noted.toString());
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> heard.only("fec").size() == 1);
    }

    // ---- a bad cable

    /** Every fault the protocol can put right, each during a command that must be carried out once. */
    @Test
    void aBadCableLosesAndRepeatsNothing() throws Exception {
        assertTrue(open().connected());
        sent();
        for (Fault fault : Fault.values()) {
            for (int i = 0; i < 4; i++) {
                modem.inside.faults(fault);
                driver.macroCommand("#CWID " + i);
            }
        }
        assertEquals(16, sent().size());
        modem.inside.faults(Fault.ANSWER_DAMAGED, Fault.LOST, Fault.ASKED_AGAIN, Fault.ANSWER_LOST);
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
    void sendsFecInPactorThreeAndFour() throws Exception {
        assertTrue(open().connected());
        sent();
        assertEquals("U 411*2 + 3 char(s) + D", driver.sendFec("CQ", new Fec(4, 1, Cycle.LONG, 2)));
        await("the end", () -> heard.only("fec").size() == 1);
        assertEquals("U 405*1 + 3 char(s) + D", driver.sendFec("CQ", new Fec(4, 5, Cycle.SHORT, 1)));
        await("the end", () -> heard.only("fec").size() == 2);
        assertEquals(List.of("#U *2", "#U 411", "text 3", "#D", "#U *1", "#U 405", "text 3", "#D"), sent());
        assertEquals("P-4 SL5", heard.states.stream().filter(s -> s.mode() == Mode.FEC && s.speed() != null)
                .toList().getLast().speed().label());
        // The modem would send these without any text.
        assertThrows(IOException.class, () -> driver.sendFec("CQ", new Fec(4, 4, Cycle.SHORT, 1)));
        assertEquals(List.of(), sent());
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
        assertFalse(modem.inside.onTheAir());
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
        SimDragon theirModem = new SimDragon(air[1]);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), options, prompts, theirs).connected());
        assertTrue(open().connected());
        link(other, theirs);
        assertEquals("P-4 SL1", heard.states.stream().filter(s -> s.speed() != null).toList().getLast().speed().label());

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
        assertEquals(List.of(), theirModem.inside.wrong);
    }

    /** The simulated modem would send its own text and take the link, as the manual says the real one does. */
    @Test
    void beingCalledDoesNotSendTheModemsOwnText() throws Exception {
        SimDragon theirModem = new SimDragon(air[1]);
        RecordingListener theirs = new RecordingListener();
        ModemDriver other = driver(theirModem, Files.createDirectory(folder.resolve("other")));
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), options, prompts, theirs).connected());
        assertTrue(open().connected());
        other.call("N0AAA", false);
        await("the link", () -> heard.only("up").size() == 1 && theirs.only("up").size() == 1);
        Thread.sleep(1_000);
        assertEquals(Role.IRS, role(heard));
        assertEquals("", text(theirs));
        assertTrue(other.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        await("the end", () -> !modem.inside.onTheAir());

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
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), new OptionValues(), prompts, theirs).connected());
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
        assertFalse(modem.inside.onTheAir());
        driver.call("N0XXX", false);
        await("the call", () -> modem.inside.onTheAir());
        sent();
        assertEquals("DD", driver.cancelCall());
        assertEquals(List.of("#DD"), sent());
        Thread.sleep(500);
        assertFalse(modem.inside.onTheAir());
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
        assertTrue(modem.inside.isInHostmode());
    }
}
