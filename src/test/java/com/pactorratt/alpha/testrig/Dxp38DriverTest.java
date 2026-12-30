package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.ModemDriver.StillSending;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.dxp38.Dxp38Modem;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The DXP38 driver with a simulated modem. How little that proves is said in {@link SimDxp38}. */
@Execution(ExecutionMode.CONCURRENT)
class Dxp38DriverTest {

    private static final Fec NORMAL = Fec.pactor1(100, 2);
    /** What each connect sends, in order. */
    private static final List<String> SETUP = List.of("8002", "807B", "8077", "8076", "8078", "80A0",
            "8006", "8084", "8083", "80EC 2100 2300", "8013 N0AAA", "8049", "804D", "8057", "80CC", "80C2", "80EE 0",
            "80EB 2", "80F5 80", "80DA", "8052", "8058", "8048", "8083");
    /** The rest of it, from the callsign on. */
    private static final List<String> SETTINGS = SETUP.subList(10, SETUP.size());
    private static final List<String> GOODBYE = List.of("8042", "80DA", "80DC", "80EE 7", "80F6 0", "80F7 2");
    private static final String LONG_TEXT =
            "The quick brown fox jumps over the lazy dog, and then it does so again. ".repeat(8);

    @TempDir
    Path folder;
    private final SimAir[] air = SimAir.pair();
    private final SimDxp38 modem = new SimDxp38(air[0]);
    private final Dxp38Modem type = new Dxp38Modem();
    private final OptionValues options = new OptionValues();
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private final List<String> log = new CopyOnWriteArrayList<>();
    /** Each write to the modem, as hex. */
    private final List<String> written = new CopyOnWriteArrayList<>();
    private final List<ModemDriver> drivers = new ArrayList<>();
    private ModemDriver driver;

    /** The other station. */
    private ModemDriver other;
    private final RecordingListener theirs = new RecordingListener();

    @AfterEach
    void nothingWasDoneThatMustNotBe() {
        drivers.forEach(d -> d.close(false));
        assertEquals(List.of(), modem.wrong, () -> String.join("\n", log));
    }

    private ModemDriver driver(ByteLink to) {
        DebugLog debugLog = new DebugLog(folder);
        debugLog.copyTo(log::add);
        ModemDriver made = type.driver(new DriverContext(debugLog, folder, () -> to, (transmit, data, from, length) -> {
            if (transmit) {
                written.add(HexFormat.ofDelimiter(" ").withUpperCase().formatHex(data, from, from + length));
            }
        }, note -> {
        }));
        drivers.add(made);
        return made;
    }

    private OpenResult open(ByteLink to) throws InterruptedException {
        options.set(Dxp38Modem.PORT.port, "COM5");
        driver = driver(to);
        return driver.open(OwnCalls.onlyPactor("n0aaa"), options, prompts, heard);
    }

    /** Connects, and forgets what that took. */
    private void connect() throws InterruptedException {
        OpenResult result = open(modem);
        assertTrue(result.connected(), result.message() + "\n" + String.join("\n", log));
        modem.sent();
    }

    private static void await(String what, BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 1_600; i++) {
            if (done.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Not in time: " + what);
    }

    /** CTS goes off at 3 and on again at 1, so with 2 left it stays off too. */
    private void awaitFullModem() throws InterruptedException {
        await("a full modem", () -> modem.textWaiting() > 1 && !modem.clearToSend());
    }

    private boolean isLogged(String part) {
        return log.stream().anyMatch(line -> line.contains(part));
    }

    private static Role role(RecordingListener from) {
        return from.states.stream().map(LinkState::role).filter(Objects::nonNull).reduce((a, b) -> b).orElse(null);
    }

    private static Mode mode(RecordingListener from) {
        return from.states.stream().map(LinkState::mode).filter(Objects::nonNull).reduce((a, b) -> b).orElse(null);
    }

    private static String text(RecordingListener from) {
        return from.only("text").stream().map(e -> e.substring(5)).collect(Collectors.joining()).replace("\\r", "\r");
    }

    private static int count(RecordingListener from, String event) {
        return from.only(event).size();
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

    private static boolean abort(ModemDriver from, AbortWhat what) throws InterruptedException {
        return from.abort(what, progress(new ArrayList<>()));
    }

    private static long millisSince(long nanos) {
        return (System.nanoTime() - nanos) / 1_000_000;
    }

    // ---- connecting

    @Test
    void setsUpWhatItReliesOnAndLeavesTheModemQuiet() throws Exception {
        assertEquals(OpenResult.connected("DXP38 1.0", "N0AAA"), open(modem));
        assertEquals(SETUP, modem.sent());
        assertEquals("N0AAA", modem.mycall());
        assertTrue(written.contains("80 EC 80 08 80 34 80 08 80 FC"));
        assertTrue(modem.isOn(0x52), "answers calls");
        assertTrue(modem.isOn(0x57), "drops text when a link ends");
        assertFalse(modem.isOn(0x59), "echo");
        assertFalse(modem.isOn(0xDC), "+? hands the link over");
        assertFalse(modem.isOn(0x58), "Listen");
        assertEquals(List.of(), prompts.said);
        assertEquals(Set.of(), driver.missing());
        assertEquals(type.fec(), driver.fec());
        assertFalse(driver.transmitInhibited());
        assertEquals(Mode.STANDBY, driver.linkState().mode());
        assertEquals("P-MODE standby", driver.linkState().modeName());
        assertEquals(Mode.STANDBY, heard.states.getLast().mode());
        assertTrue(isLogged("product 3800, S28 1.0, LOD 1.0, BOOT 1.0, hardware 0002"));

        driver.close(false);
        assertEquals(GOODBYE, modem.sent());
        assertFalse(modem.isOn(0x52), "answers calls without a program");
        assertTrue(modem.inStandby());
        assertFalse(modem.isOpen());
        assertFalse(driver.isOpen());
        assertEquals(List.of(), heard.only("up", "down", "call", "fec", "lost"));
        driver.close(true);
        assertEquals(List.of(), modem.sent());
        // Nothing of it stays in the way of the next one.
        connect();
    }

    // ---- the user's settings

    private void init(String lines) throws Exception {
        Files.createDirectories(folder.resolve("modems/DXP38"));
        Files.writeString(folder.resolve("modems/DXP38/init.ini"), "[INIT]\n" + lines + "\n");
    }

    private ModemParameters parameters() {
        return type.parameters(folder, options);
    }

    private ModemParameter parameter(String key) {
        return parameters().all().stream().filter(p -> p.key().equals(key)).findFirst().orElseThrow();
    }

    /** The modem gets the standard back at disconnect. */
    @Test
    void theUsersSettings() throws Exception {
        init("MAX UP = 5\nSPEED = 0\nHUFFMAN = off\nTONES = 1500, 1700\nFILTER = 1\nMAX ERRORS = 40\n"
                + "TRANSMIT DELAY = 20");
        assertTrue(open(modem).connected());
        List<String> sent = modem.sent();
        assertEquals("80EC 1500 1700", sent.get(9));
        assertFalse(sent.contains("80EB 2"), "the standard filter");
        assertEquals(List.of(), prompts.warnings);
        assertEquals(5, modem.value(0xF2));
        assertEquals(0, modem.value(0xF0));
        assertEquals(1, modem.value(0xEB));
        assertEquals(40, modem.value(0xF5));
        assertEquals(20, modem.value(0xE1));
        assertFalse(modem.isOn(0xD9), "Huffman");
        assertEquals(64, type.noAnswerSeconds());
        // Only what the user wants, not all there is.
        assertEquals(-1, modem.value(0xF4));

        driver.close(false);
        assertEquals(3, modem.value(0xF2));
        assertEquals(2, modem.value(0xF0));
        assertEquals(2, modem.value(0xEB));
        assertEquals(80, modem.value(0xF5));
        assertEquals(10, modem.value(0xE1));
        assertTrue(modem.isOn(0xD9), "Huffman");
        assertTrue(modem.sent().contains("80EC 2100 2300"));
    }

    @Test
    void withoutAnyItIsAsBefore() throws Exception {
        type.prepareFiles(folder);
        assertTrue(open(modem).connected());
        assertEquals(SETUP, modem.sent());
        assertEquals(120, type.noAnswerSeconds());
    }

    @Test
    void whatTheModemDoesNotTakeIsNamed() throws Exception {
        modem.lacks(0xF2);
        init("MAX UP = 5\nTONES = 2125 2295\nMAX DOWN = 300\nWRU = ON\nSPEEED = 1\nMAX TRY = 3");
        assertTrue(open(modem).connected());
        String said = String.join("\n", prompts.warnings);
        assertTrue(said.contains("MAX UP = 5: the DXP38 didn't take it."), said);
        assertTrue(said.contains("TONES = 2125 2295: must be two tones of 300 to 3000 Hz, 200 Hz apart"), said);
        assertTrue(said.contains("MAX DOWN = 300: must be 1 to 255."), said);
        assertTrue(said.contains("WRU = ON: With ON the modem answers by itself"), said);
        assertTrue(said.contains("SPEEED = 1: PactorRATT has no setting with that name."), said);
        assertEquals(3, modem.value(0xF3));
        assertTrue(modem.sent().contains("80EC 2100 2300"));
    }

    @Test
    void aChangeInTheEditorCountsAtOnce() throws Exception {
        connect();
        assertFalse(parameters().modemShowsThem());
        assertEquals(List.of(), parameters().backups());
        parameters().choose(parameter("MAX UP"), "4");
        assertTrue(driver.setParameter("MAX UP", "4"));
        assertEquals(4, modem.value(0xF2));
        assertEquals("4", parameters().chosen(parameter("MAX UP")));
        assertTrue(driver.setParameter("MAX UP", null));
        assertEquals(3, modem.value(0xF2));
        assertTrue(driver.setParameter("TONES", "1900 2100"));
        assertTrue(modem.sent().contains("80EC 1900 2100"));
        assertFalse(driver.setParameter("WRU", "ON"));
        driver.call("N0ZZZ", false);
        assertFalse(driver.setParameter("MAX UP", "9"));
        assertEquals(3, modem.value(0xF2));
    }

    @Test
    void theEditorsList() {
        assertEquals(List.of("TONES", "FILTER", "+? OVER"), keys(Access.RISKY));
        assertEquals(List.of("ECHO", "CROSS CODE", "WRU"), keys(Access.LOCKED));
        assertEquals(List.of("MYCALL", "FEC RATE", "FEC REPEAT"), keys(Access.ELSEWHERE));
        // The only one of the user's that PactorRATT has another default for than the modem.
        assertEquals("OFF", parameters().usual(parameter("+? OVER")));
        assertEquals("ON", parameter("+? OVER").factory());
        assertNull(parameters().usual(parameter("CONNECT")));
        for (ModemParameter shown : parameters().all()) {
            assertTrue(shown.manual().contains("$80"), shown.key());
            if (shown.changeable()) {
                assertNull(parameters().problem(shown, shown.factory()), shown.key());
            } else {
                assertEquals(shown.why(), parameters().problem(shown, "1"));
            }
        }
    }

    private List<String> keys(Access access) {
        return parameters().all().stream().filter(p -> p.access() == access).map(ModemParameter::key).toList();
    }

    /** From the first command to the last, so that no call comes in between. */
    @Test
    void theUserDoesNotAnswerCalls() throws Exception {
        init("CONNECT = OFF");
        withPtc();
        assertTrue(open(modem).connected());
        assertEquals(List.of(), prompts.warnings);
        List<String> sent = modem.sent();
        assertTrue(sent.contains("8042"), sent.toString());
        assertFalse(sent.contains("8052"), sent.toString());
        assertFalse(modem.isOn(0x52), "answers calls");
        other.call("N0AAA", false);
        Thread.sleep(1_500);
        assertEquals(List.of(), heard.only("up"));
        other.cancelCall();
        // "Use the standard" in the editor, and off again.
        assertTrue(driver.setParameter("CONNECT", null));
        assertTrue(modem.isOn(0x52), "answers calls");
        assertTrue(driver.setParameter("CONNECT", "OFF"));
        assertFalse(modem.isOn(0x52), "answers calls");
        modem.sent();
        driver.close(false);
        assertEquals(GOODBYE, modem.sent());
    }

    /** The end of the line stays in the modem meanwhile, and holds up what the driver tells it. */
    @Test
    void theUserWantsToHandOverWithinAText() throws Exception {
        init("+? OVER = ON");
        withPtc();
        assertTrue(open(modem).connected());
        assertEquals(List.of(), prompts.warnings);
        assertFalse(modem.sent().contains("80CC"));
        assertTrue(modem.isOn(0xDC), "+? hands the link over");
        linkUp();
        driver.sendText("your turn+?\nand more");
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        assertEquals("your turn", text(theirs));
        other.sendThenChangeover("thanks");
        await("the rest", () -> text(theirs).equals("your turn\rand more\r"));
        assertEquals("thanks\r", text(heard));
        // Once more, and the other end goes.
        driver.sendText("bye+?");
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        other.sendThenDisconnect("");
        await("the end", () -> count(heard, "down") == 1);
        // Back to text only, though the last line end was still in the modem.
        assertTrue(driver.setParameter("+? OVER", null));
        assertFalse(modem.isOn(0xDC), "+? hands the link over");
        modem.sent();
        driver.close(false);
        assertEquals(GOODBYE, modem.sent());
    }

    /** One that only knows how to hand over: then the text must not be changed when that is what the user wants. */
    @Test
    void aModemThatDoesNotTakeWhatTheUserWantsForTheOver() throws Exception {
        modem.lacks(0xCC);
        modem.lacks(0xDC);
        init("+? OVER = ON");
        withPtc();
        assertTrue(open(modem).connected());
        String said = String.join("\n", prompts.warnings);
        assertTrue(said.contains("+? OVER = ON: the DXP38 didn't take it."), said);
        linkUp();
        driver.sendText("your turn+?");
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        assertEquals("your turn", text(theirs));
    }

    // ---- when connecting fails

    @Test
    void nothingSwitchedOn() throws Exception {
        modem.switchOff();
        OpenResult result = open(modem);
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().startsWith("No answer from a DXP38 on COM5 at 9600 8N1."), result.message());
        assertTrue(result.message().contains("CTS line is off"), result.message());
        // Until it has answered, nothing goes out that could harm a modem in its file loader.
        assertEquals(List.of("80 02"), written.stream().distinct().toList());

        // The port stays open for typed commands, but only harmless ones.
        assertTrue(driver.isOpen());
        driver.sendTyped(List.of("8077"));
        assertEquals("80 77", written.getLast());
        assertThrows(IOException.class, () -> driver.sendTyped(List.of("80F6 8000")));
        assertThrows(IOException.class, () -> driver.sendText("no"));
        assertThrows(IOException.class, driver::linkState);
        assertFalse(abort(driver, AbortWhat.LINK));
        driver.close(false);
        assertFalse(modem.isOpen());
        assertEquals(List.of(), heard.events);
    }

    @Test
    void theWrongSpeed() throws Exception {
        options.set(Dxp38Modem.PORT.baud, 4_800);
        OpenResult result = open(modem);
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().startsWith("No answer from a DXP38 on COM5 at 4800 8N1."), result.message());
        assertTrue(result.message().contains("It always uses 9600 8N1."), result.message());
    }

    @Test
    void somethingElseOnThePort() throws Exception {
        for (ScriptedLink device : List.of(
                // Something that talks, and something that only sends back what it gets.
                new ScriptedLink(write -> "$GPGGA,120000\r\ncmd:".getBytes(StandardCharsets.US_ASCII)),
                new ScriptedLink(byte[]::clone))) {
            written.clear();
            OpenResult result = open(device);
            assertEquals(OpenResult.Outcome.FAILED, result.outcome());
            assertTrue(result.message().startsWith("Something answered on COM5, but not as a DXP38 does."),
                    result.message());
            assertEquals(List.of("80 02"), written.stream().distinct().toList());
            assertEquals(List.of(), heard.events);
        }
    }

    @Test
    void anotherModemIsLeftAlone() throws Exception {
        SimPtc2 ptc = new SimPtc2(air[1]);
        OpenResult result = open(ptc);
        assertTrue(result.message().startsWith("No answer from a DXP38 on COM5"), result.message());
        assertEquals(List.of(), ptc.typed);
        assertEquals(List.of(), ptc.wrong);
    }

    @Test
    void damagedFirmware() throws Exception {
        modem.unitStatus(0x02);
        OpenResult result = open(modem);
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("reports a fault in its firmware ($8002)"), result.message());
        assertEquals(List.of("8002"), modem.sent());
    }

    /** A letter that arrives during its tests would open one of its menus. */
    @Test
    void aModemThatWasJustSwitchedOn() throws Exception {
        modem.switchOff();
        modem.switchOn();
        assertEquals(OpenResult.connected("DXP38 1.0", "N0AAA"), open(modem));
        assertEquals(List.of(), heard.only("text"));
    }

    @Test
    void whatAnotherProgramLeftRunningIsEnded() throws Exception {
        modem.leftCalling();
        assertTrue(modem.onTheAir());
        connect();
        assertFalse(modem.onTheAir());
        assertEquals(List.of(), heard.only("up", "down", "call"));
    }

    /** It is in front of everything else, so the modem can't answer until it is gone. */
    @Test
    void whatAnotherProgramLeftInTheInputIsCleared() throws Exception {
        modem.inPMode().leftInInput('l', 'e', 'f', 't');
        connect();
        assertEquals(1, modem.cleared);
        assertTrue(isLogged("DTR off for 350 ms"));
        driver.close(false);

        // Half a command. What comes first after it is misread, whatever it is.
        modem.leftInInput(0x80);
        connect();
        assertEquals(List.of("not P-MODE: 8080", "text without a link or FEC: \u0002"), modem.wrong);
        modem.wrong.clear();
    }

    @Test
    void whatItCanDoWithout() throws Exception {
        for (int code : new int[] {0x7B, 0x76, 0x78, 0xA0, 0x49, 0x4D, 0x57, 0xC2, 0xEE, 0xEB, 0xF5, 0xDA}) {
            modem.lacks(code);
        }
        assertEquals(OpenResult.connected("DXP38 1.0", "N0AAA"), open(modem));
        // Then nobody can say whether transmitting is blocked.
        assertEquals(Set.of(Feature.XMIT_INHIBIT), driver.missing());
        assertTrue(isLogged("The DXP38 refused $80EB: it doesn't know that command. Going on without it"));
        assertEquals(List.of(), prompts.said);
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> count(heard, "fec") == 1);
    }

    /**
     * The first of the values it takes for commands is a software reset. So P-MODE is selected again, and everything
     * that counts is set after that.
     */
    @Test
    void aModemThatTakesTheTonesForCommands() throws Exception {
        modem.refusesTonesAtOnce();
        withPtc();
        assertEquals(OpenResult.connected("DXP38 1.0", "N0AAA"), open(modem));
        List<String> sent = modem.sent();
        assertEquals(SETUP.subList(0, 9), sent.subList(0, 9));
        assertEquals(List.of("80EC", "8008", "8034", "8008", "80FC", "8084", "8083"), sent.subList(9, 16));
        assertEquals(SETTINGS, sent.subList(16, sent.size()));
        assertTrue(isLogged("The DXP38 refused $80EC: it doesn't know that command. Going on without it"));
        assertEquals("N0AAA", modem.mycall());
        assertFalse(modem.isOn(0xDC), "+? hands the link over");
        linkUp();
        chat(driver, heard, other, theirs);
        assertEquals(List.of(), heard.only("lost"));
    }

    /** One that refuses them as a whole, or doesn't answer at all, gets the same. */
    @Test
    void aModemThatDoesNotTakeTheTones() throws Exception {
        modem.lacks(0xEC);
        assertTrue(open(modem).connected());
        List<String> sent = modem.sent();
        assertEquals(List.of("80EC 2100 2300", "8084", "8083"), sent.subList(9, 12));
        assertEquals(SETTINGS, sent.subList(12, sent.size()));
        driver.close(false);
        modem.lose(0x7F);
        assertTrue(open(modem).connected());
        assertTrue(isLogged("No answer to $80EC (TONES 2100 2300). Going on without it"));
        sent = modem.sent();
        assertEquals(SETTINGS, sent.subList(sent.size() - SETTINGS.size(), sent.size()));
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> count(heard, "fec") == 1);
    }

    @Test
    void whatItCanNotDoWithout() throws Exception {
        // One that is in P-MODE already may not know the way there from CLOVER.
        modem.lacks(0x84).inPMode();
        connect();
        driver.close(false);
        modem.lacks(0x83);
        modem.sent();
        OpenResult result = open(modem);
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertEquals("The DXP38 refused $8083: it doesn't know that command.", result.message());
        // What may have been changed by then is put back, and the port stays open for a look.
        List<String> sent = modem.sent();
        assertEquals(SETUP.subList(0, 9), sent.subList(0, 9));
        assertEquals(GOODBYE, sent.subList(9, sent.size()));
        assertTrue(driver.isOpen());
    }

    @Test
    void anotherOfHalsModems() throws Exception {
        modem.product(0x4100);
        assertEquals(OpenResult.connected("DSP4100 1.0", "N0AAA"), open(modem));
        assertTrue(isLogged("product 4100"));
    }

    @Test
    void callsigns() throws Exception {
        driver = driver(modem);
        OpenResult result = driver.open(OwnCalls.onlyPactor("N0AAA/MOBILE"), options, prompts, heard);
        assertEquals(OpenResult.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("up to 8 characters"), result.message());
        assertEquals(List.of(), written);

        // Without one it can listen and send FEC, but not call.
        driver = driver(modem);
        assertEquals(OpenResult.connected("DXP38 1.0", ""), driver.open(OwnCalls.onlyPactor(" "), options, prompts, heard));
        assertEquals("", modem.mycall());
        assertThrows(IOException.class, () -> driver.call("N0BBB", false));
        driver.close(false);

        connect();
        for (String wrong : List.of("N0AAA/MOBILE", "N0AAA,3582.6", "", "N0 AAA")) {
            assertThrows(IOException.class, () -> driver.call(wrong, false), wrong);
        }
        assertEquals(List.of(), modem.sent());
    }

    /** @param afterMs from the start of the connect */
    private Object cancelledAfter(int afterMs) throws InterruptedException {
        AtomicReference<Object> end = new AtomicReference<>();
        Thread connecting = new Thread(() -> {
            try {
                end.set(open(modem));
            } catch (Throwable t) {
                end.set(t);
            }
        });
        connecting.start();
        Thread.sleep(afterMs);
        connecting.interrupt();
        connecting.join(20_000);
        assertFalse(connecting.isAlive());
        return end.get();
    }

    @Test
    void cancellingAConnect() throws Exception {
        modem.slowly(20);
        for (int afterMs : List.of(50, 500, 1_200)) {
            assertInstanceOf(InterruptedException.class, cancelledAfter(afterMs), "after " + afterMs);
            assertFalse(modem.isOpen());
            assertFalse(driver.isOpen());
            assertFalse(modem.onTheAir());
        }
        // Even if nothing answers.
        modem.switchOff();
        assertInstanceOf(InterruptedException.class, cancelledAfter(1_200));
        assertFalse(modem.isOpen());
        assertEquals(List.of(), heard.events);
    }

    // ---- a modem that goes away

    @Test
    void aModemThatStopsAnswering() throws Exception {
        connect();
        modem.switchOff();
        await("the loss", () -> count(heard, "lost") > 0);
        assertEquals(List.of("lost The DXP38 stopped answering."), heard.only("lost"));
        assertFalse(driver.isOpen());
        assertThrows(IOException.class, () -> driver.sendText("no"));
        driver.close(false);
        assertEquals(1, count(heard, "lost"));
    }

    /** It answers other things, so it isn't gone. */
    @Test
    void aModemThatDoesNotTellItsLights() throws Exception {
        modem.withoutLights();
        connect();
        Thread.sleep(13_000);
        assertEquals(List.of(), heard.only("lost"));
        assertTrue(written.stream().filter("80 02"::equals).count() >= 3);
        assertEquals(Mode.STANDBY, driver.linkState().mode());
        driver.call("N0XXX", false);
        assertTrue(modem.onTheAir());
        assertEquals("$8006", driver.cancelCall());
        assertFalse(modem.onTheAir());
    }

    /** E2005, 3.1: every program has to look out for this one, because all settings are gone. */
    @Test
    void aModemThatWasReset() throws Exception {
        connect();
        modem.reset();
        await("the loss", () -> count(heard, "lost") > 0);
        assertEquals(List.of("lost The DXP38 was reset, or switched off and on. Connect again."), heard.only("lost"));
        assertFalse(modem.isOpen());
        driver.close(false);
        connect();
    }

    @Test
    void aPortThatFails() throws Exception {
        connect();
        modem.close();
        await("the loss", () -> count(heard, "lost") > 0);
        driver.close(false);
        assertEquals(1, count(heard, "lost"));
    }

    // ---- Listen

    @Test
    void listensForOthers() throws Exception {
        connect();
        air[1].send("FEC\tN0BBB\t*\t4351");
        Thread.sleep(300);
        assertEquals(List.of(), heard.only("text"));
        driver.setListen(true);
        assertEquals(List.of("8058", "8083"), modem.sent());
        assertEquals(Mode.LISTEN, driver.linkState().mode());
        air[1].send("FEC\tN0BBB\t*\t4351");
        await("the text", () -> text(heard).equals("CQ"));
        air[1].send("DATA\tN0BBB\tN0CCC\t6869");
        await("a link of others", () -> text(heard).equals("CQhi"));

        // It listens again by itself afterwards.
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> count(heard, "fec") == 1);
        assertEquals(Mode.LISTEN, driver.linkState().mode());
        modem.sent();
        driver.setListen(true);
        assertEquals(List.of(), modem.sent());
        driver.setListen(false);
        assertEquals(List.of("8048", "8083"), modem.sent());
        assertEquals(Mode.STANDBY, driver.linkState().mode());

        driver.setListen(true);
        modem.sent();
        driver.close(false);
        assertEquals(List.of("8042", "8048", "8083"), modem.sent().subList(0, 3));
        assertFalse(modem.isOn(0x58));
    }

    /** As E2005 of 2006 says, though HAL's manual of 1999 has it. */
    @Test
    void aFirmwareWithoutListen() throws Exception {
        modem.withoutListen();
        connect();
        assertEquals(Set.of(Feature.LISTEN), driver.missing());
        assertEquals(List.of("notice No Listen"), prompts.said);
        assertThrows(IOException.class, () -> driver.setListen(true));
        driver.setListen(false);
        assertEquals(List.of(), modem.sent());

        driver.sendFec("CQ", NORMAL);
        await("the end", () -> count(heard, "fec") == 1);
        withPtc();
        linkUp();
        driver.sendThenDisconnect("bye");
        await("the end", () -> count(heard, "down") == 1);
        driver.close(false);
        assertFalse(modem.sent().contains("8048"));

        // The user has read it.
        connect();
        assertEquals(Set.of(Feature.LISTEN), driver.missing());
        assertEquals(1, prompts.said.size());
    }

    @Test
    void listenDuringALink() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.setListen(true);
        assertFalse(modem.sent().contains("8058"));
        assertTrue(abort(driver, AbortWhat.LINK));
        await("Listen", () -> modem.isOn(0x58) && mode(heard) == Mode.LISTEN);
    }

    // ---- links

    private static DriverContext theirContext(Path folder, ByteLink port) {
        return new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        });
    }

    private void withPtc() throws Exception {
        Path theirFolder = Files.createDirectory(folder.resolve("other"));
        SimPtc2 theirModem = new SimPtc2(air[1]);
        other = new Ptc2Modem().driver(theirContext(theirFolder, theirModem));
        drivers.add(other);
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), new OptionValues(), new RecordingPrompts(true), theirs).connected());
    }

    private void withPk232() throws Exception {
        Path theirFolder = Files.createDirectory(folder.resolve("other"));
        Rig.knownFirmware(theirFolder);
        SimTnc theirTnc = new SimTnc(air[1], false);
        other = new Pk232Modem().driver(theirContext(theirFolder, theirTnc));
        drivers.add(other);
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), new OptionValues(), prompts, theirs).connected());
    }

    private void link(ModemDriver caller, String to, RecordingListener callers, RecordingListener calleds)
            throws Exception {
        int links = count(callers, "up");
        // The roles of the last link would do for this one otherwise.
        heard.states.clear();
        theirs.states.clear();
        caller.call(to, false);
        await("the link", () -> count(callers, "up") == links + 1 && count(calleds, "up") == links + 1);
        await("the roles", () -> role(callers) == Role.ISS && role(calleds) == Role.IRS);
    }

    /** This end calls. */
    private void linkUp() throws Exception {
        link(driver, "n0bbb", heard, theirs);
    }

    private void beCalled() throws Exception {
        link(other, "N0AAA", theirs, heard);
    }

    /** Everything a chat needs, from the end that called. */
    private void chat(ModemDriver caller, RecordingListener callers, ModemDriver called, RecordingListener calleds)
            throws Exception {
        assertEquals("12 char(s)", caller.sendText("hello\nthere"));
        await("the text", () -> text(calleds).equals("hello\rthere\r"));
        caller.sendThenChangeover("over to you");
        await("the changeover", () -> role(callers) == Role.IRS && role(calleds) == Role.ISS);
        await("its text", () -> text(calleds).equals("hello\rthere\rover to you\r"));
        called.sendText("thanks");
        await("the answer", () -> text(callers).equals("thanks\r"));
        caller.seize();
        await("the seize", () -> role(callers) == Role.ISS && role(calleds) == Role.IRS);
        caller.changeoverNow();
        await("the changeover", () -> role(callers) == Role.IRS && role(calleds) == Role.ISS);
        called.sendThenDisconnect("bye");
        await("the end", () -> count(callers, "down") == 1 && count(calleds, "down") == 1);
        // Nobody ever sees their own text as the other's.
        assertEquals("thanks\rbye\r", text(callers));
        assertEquals("hello\rthere\rover to you\r", text(calleds));
    }

    @Test
    void callingAPtc() throws Exception {
        withPtc();
        connect();
        linkUp();
        assertEquals("up N0BBB", heard.only("up").getFirst());
        assertEquals("P-I 100", driver.linkState().speed().label());
        chat(driver, heard, other, theirs);
        assertEquals(List.of("8019 N0BBB", "text hello\rthere\rover to you\r", "800C", "8087", "800C"), modem.sent());
        assertEquals(List.of("down the link was disconnected"), heard.only("down"));
    }

    @Test
    void callingAPk232() throws Exception {
        withPk232();
        connect();
        linkUp();
        chat(driver, heard, other, theirs);
    }

    @Test
    void calledByAPtc() throws Exception {
        withPtc();
        connect();
        beCalled();
        assertEquals("up N0BBB", heard.only("up").getFirst());
        chat(other, theirs, driver, heard);
        assertEquals(List.of("text thanks\rbye\r", "8007"), modem.sent());
    }

    @Test
    void calledByAPk232() throws Exception {
        withPk232();
        connect();
        beCalled();
        chat(other, theirs, driver, heard);
    }

    /**
     * It confirms a command together with its value or callsign. Read as reports, {@code $80EB $8002} would swallow the
     * next answer, and the 1 in a callsign would hide the other station's text.
     */
    @Test
    void aModemThatRepeatsValuesToo() throws Exception {
        modem.repeatsValues();
        withPtc();
        long started = System.nanoTime();
        assertEquals(OpenResult.connected("DXP38 1.0", "N0AAA"), open(modem));
        // Not one answer was missed: each would have cost a second.
        assertTrue(millisSince(started) < 1_000 || !isLogged("No answer to"), String.join("\n", log));
        assertFalse(isLogged("No answer to"));
        assertFalse(isLogged("P-MODE is selected again"));
        assertEquals(SETUP, modem.sent());
        for (int times = 2; times <= 5; times++) {
            driver.sendFec("CQ", Fec.pactor1(200, times));
            int sends = times - 1;
            await("the end", () -> count(heard, "fec") == sends);
        }
        assertEquals(List.of("80F6 1", "80F7 5", "801C", "text CQ\r", "8007"),
                modem.sent().subList(15, 20));
        // Nobody has this callsign. All that matters is what its letters look like.
        driver.call("1N0", false);
        await("the end", () -> count(heard, "call") == 1);
        linkUp();
        chat(driver, heard, other, theirs);
        driver.close(false);
        assertFalse(isLogged("No answer to"));
        assertFalse(isLogged("may not be left"));
    }

    @Test
    void overTheLongPath() throws Exception {
        withPk232();
        connect();
        driver.call("N0BBB", true);
        await("the link", () -> count(heard, "up") == 1 && count(theirs, "up") == 1);
        assertEquals(List.of("801A N0BBB"), modem.sent());
        assertEquals("up N0BBB via LONGPATH", heard.only("up").getFirst());
        assertEquals("up N0AAA via LONGPATH", theirs.only("up").getFirst());
    }

    @Test
    void aCallNobodyAnswers() throws Exception {
        connect();
        driver.call("N0XXX", false);
        assertEquals("calling", driver.linkState().modeName());
        assertEquals("The DXP38 is still busy.",
                assertThrows(IOException.class, () -> driver.call("N0YYY", false)).getMessage());
        assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertThrows(IOException.class, () -> driver.sendText("no"));
        await("the end", () -> count(heard, "call") == 1);
        assertFalse(modem.onTheAir());

        driver.call("N0XXX", false);
        assertTrue(modem.onTheAir());
        modem.sent();
        assertEquals("$8006", driver.cancelCall());
        assertEquals(List.of("8006"), modem.sent());
        assertFalse(modem.onTheAir());
        Thread.sleep(500);
        assertEquals(1, count(heard, "call"));
        assertEquals(List.of(), heard.only("up", "down"));
        assertEquals(Mode.STANDBY, driver.linkState().mode());
        // And again at once.
        driver.call("N0XXX", false);
        assertTrue(modem.onTheAir());
    }

    @Test
    void aCallWhoseAnswerIsLostIsStopped() throws Exception {
        connect();
        modem.lose(0x19);
        IOException e = assertThrows(IOException.class, () -> driver.call("N0XXX", false));
        assertFalse(e instanceof StillSending, e.toString());
        assertEquals(List.of("8019 N0XXX", "8006"), modem.sent());
        assertFalse(modem.onTheAir());
        Thread.sleep(500);
        assertEquals(List.of(), heard.only("call", "up", "down"));
    }

    @Test
    void aFailedCallThatGoesOnCanBeCancelled() throws Exception {
        modem.callTimeoutMs = 120_000;
        connect();
        modem.ignores(0x06).lose(0x19);
        IOException e = assertThrows(IOException.class, () -> driver.call("N0XXX", false));
        assertInstanceOf(StillSending.class, e);
        assertTrue(e.getMessage().startsWith("The DXP38 may still be calling."), e.getMessage());
        assertTrue(modem.onTheAir());
        // A second one doesn't take the way to cancel it away.
        assertEquals("The DXP38 is still busy.",
                assertThrows(StillSending.class, () -> driver.call("N0YYY", false)).getMessage());
        modem.heeds(0x06);
        driver.cancelCall();
        assertFalse(modem.onTheAir());
        assertEquals(List.of(), heard.only("call", "up", "down"));
    }

    @Test
    void fecWhoseAnswerIsLostIsStopped() throws Exception {
        connect();
        modem.lose(0x1C);
        IOException e = assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertFalse(e instanceof StillSending, e.toString());
        assertFalse(modem.onTheAir());
        Thread.sleep(500);
        assertEquals(List.of(), heard.only("fec"));
    }

    @Test
    void failedFecThatGoesOnIsToldAndCanBeAborted() throws Exception {
        connect();
        modem.ignores(0x06).lose(0x1C);
        IOException e = assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertInstanceOf(StillSending.class, e);
        assertTrue(e.getMessage().startsWith("The DXP38 may still be sending. Press Abort."), e.getMessage());
        assertTrue(modem.onTheAir());
        assertEquals(List.of(), heard.only("fec"));
        modem.heeds(0x06);
        assertTrue(abort(driver, AbortWhat.FEC));
        assertFalse(modem.onTheAir());
        await("the end", () -> count(heard, "fec") == 1);
    }

    /** Neither end may take a character for something else (2.3), and by default {@code +?} hands the link over. */
    @Test
    void anyCharacterGoesThrough() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText("caf\u00e9 \u0080\u0081\u0082 what+? ZZZZ\n\u00fc\u00ff");
        await("the text", () -> text(theirs).endsWith("\u00fc\u00ff\r"));
        assertEquals("caf\u00e9 \u0080\u0081\u0082 what+? ZZZZ\r\u00fc\u00ff\r", text(theirs));
        assertEquals(Role.ISS, role(heard));
        driver.sendThenChangeover("");
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        air[1].send("DATA\tN0BBB\tN0AAA\t" + HexFormat.of().formatHex(
                "a\u0080\u0081b\u00e9\r\nc\nd\r".getBytes(StandardCharsets.ISO_8859_1)));
        await("the answer", () -> text(heard).endsWith("d\r"));
        assertEquals("a\u0080\u0081b\u00e9\rc\\nd\r", text(heard));
    }

    @Test
    void aModemThatStillTakesOverInAText() throws Exception {
        modem.lacks(0xCC);
        withPtc();
        connect();
        linkUp();
        driver.sendText("what+? really");
        await("the text", () -> text(theirs).endsWith("really\r"));
        assertEquals("what+ ? really\r", text(theirs));
        assertEquals(Role.ISS, role(heard));
    }

    /** It was told not to echo, but if it does, the stream switch keeps the two apart. */
    @Test
    void aModemThatEchoesAnyway() throws Exception {
        modem.echoesAnyway();
        withPtc();
        connect();
        linkUp();
        chat(driver, heard, other, theirs);
    }

    @Test
    void piecesArriveOneByteAtATime() throws Exception {
        withPk232();
        modem.slowly(4);
        connect();
        linkUp();
        chat(driver, heard, other, theirs);
        assertEquals(List.of(), heard.only("lost"));
    }

    // ---- text on its way

    /** All of it arrives, in order, and never more is in the modem than it asks for. */
    @Test
    void aLongText() throws Exception {
        withPtc();
        modem.ctsLate(20);
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        driver.sendThenDisconnect("the end");
        await("the end", () -> count(heard, "down") == 1);
        await("all of it", () -> count(theirs, "down") == 1);
        assertEquals(LONG_TEXT + "\rthe end\r", text(theirs));
        assertEquals(List.of("8019 N0BBB", "text " + LONG_TEXT + "\rthe end\r", "8007"), modem.sent());
        assertEquals(0, modem.cleared);
    }

    @Test
    void unsentTextIsDropped() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        await("some of it", () -> text(theirs).length() > 40);
        assertEquals("$800C", driver.changeoverNow());
        await("the changeover", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        int got = text(theirs).length();
        assertTrue(got < LONG_TEXT.length() / 2, "got " + got);
        assertTrue(LONG_TEXT.startsWith(text(theirs)));
        // Nor does it come later.
        other.sendThenChangeover("your turn");
        await("the changeover", () -> role(heard) == Role.ISS);
        driver.sendText("new");
        await("the new text", () -> text(theirs).endsWith("new\r"));
        assertEquals(got + 4, text(theirs).length());
    }

    /** The other station takes the link in the middle of a text, and hands it back. Nothing is lost by that. */
    @Test
    void takenInTheMiddleOfAText() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        await("some of it", () -> text(theirs).length() > 40);
        other.seize();
        await("the seize", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        other.sendThenChangeover("wait");
        await("the changeover", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);
        await("the rest", () -> text(theirs).length() == LONG_TEXT.length() + 1);
        assertEquals(LONG_TEXT + "\r", text(theirs));
        assertEquals("wait\r", text(heard));
        assertEquals(0, modem.cleared);
    }

    /** What is left in the modem's input would hold up the command, so it has to go. The rest of the text goes on. */
    @Test
    void takingTheLinkBackInTheMiddleOfAText() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        await("some of it", () -> text(theirs).length() > 40);
        // As when a cycle takes its real time: the block is full, and so is the input behind it.
        modem.jam(true);
        awaitFullModem();
        other.seize();
        await("the seize", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        modem.jam(false);
        int left = modem.textWaiting();
        assertTrue(left <= 5, left + " characters");
        assertEquals("$8087 (a few characters that were waiting in the modem are lost)", driver.seize());
        assertEquals(1, modem.cleared);
        await("the seize", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);
        await("the rest", () -> text(theirs).endsWith("again. \r"));
        String got = text(theirs);
        assertEquals(LONG_TEXT.length() + 1 - left, got.length());
        int same = 0;
        while (same < got.length() && got.charAt(same) == LONG_TEXT.charAt(same)) {
            same++;
        }
        assertEquals((LONG_TEXT + "\r").substring(same + left), got.substring(same));
    }

    /**
     * With characters of this end in the modem, no question gets an answer, and the other end can keep the link for minutes
     * without sending anything. That isn't a dead modem.
     */
    @Test
    void aLongSilenceAfterTheLinkWasTaken() throws Exception {
        init("MAX ERRORS = 10");
        withPtc();
        assertTrue(open(modem).connected());
        linkUp();
        driver.sendText(LONG_TEXT);
        await("some of it", () -> text(theirs).length() > 40);
        modem.jam(true);
        awaitFullModem();
        other.seize();
        await("the seize", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        modem.jam(false);
        assertTrue(modem.textWaiting() > 0);
        // From the first question without an answer on, it waits as long as a call can take, and 10 s more.
        await("a second try without the text", () -> modem.cleared > 0 || count(heard, "lost") > 0);
        Thread.sleep(2_000);
        assertEquals(List.of(), heard.only("lost"));
        assertTrue(driver.isOpen());
        assertEquals(0, modem.textWaiting());
        other.sendThenChangeover("still here");
        await("the changeover", () -> role(heard) == Role.ISS && role(theirs) == Role.IRS);
        await("the rest", () -> text(theirs).endsWith("again. \r"));
    }

    @Test
    void takingTheLinkWhenItIsHereAlready() throws Exception {
        withPtc();
        connect();
        linkUp();
        modem.sent();
        assertThrows(IOException.class, driver::seize);
        driver.sendThenChangeover("");
        await("the changeover", () -> role(heard) == Role.IRS);
        assertThrows(IOException.class, driver::changeoverNow);
        assertEquals(List.of("800C"), modem.sent());
    }

    /** What was meant for one station must not go to the next, and some of it may still be in the modem. */
    @Test
    void theTextOfALinkThatEndedIsGone() throws Exception {
        withPtc();
        connect();
        linkUp();
        modem.jam(true);
        driver.sendText(LONG_TEXT);
        awaitFullModem();
        assertTrue(abort(other, AbortWhat.LINK));
        air[1].send("DISC\tN0BBB\tN0AAA\t");
        await("the end", () -> count(heard, "down") == 1);
        modem.jam(false);
        await("an empty modem", () -> modem.textWaiting() == 0);
        assertTrue(isLogged("text of the last link may still be in it"));
        int got = text(theirs).length();
        linkUp();
        driver.sendText("new");
        await("the new text", () -> text(theirs).endsWith("new\r"));
        assertEquals(got + 4, text(theirs).length());
    }

    @Test
    void aCableWithoutCts() throws Exception {
        modem.withoutCtsWire();
        withPtc();
        connect();
        assertEquals(List.of("notice DXP38 cable"), prompts.said);
        assertTrue(isLogged("CTS stays off"));
        linkUp();
        driver.sendThenDisconnect("slow, but it gets there");
        await("the end", () -> count(heard, "down") == 1 && count(theirs, "down") == 1);
        assertEquals("slow, but it gets there\r", text(theirs));
    }

    /** The same by the user's choice. */
    @Test
    void withoutFlowControl() throws Exception {
        modem.withoutCtsWire();
        options.set(Dxp38Modem.PORT.flowControl, "NONE");
        withPtc();
        connect();
        assertEquals(List.of(), prompts.said);
        linkUp();
        driver.sendThenDisconnect("slow too");
        await("the end", () -> count(heard, "down") == 1 && count(theirs, "down") == 1);
        assertEquals("slow too\r", text(theirs));
    }

    // ---- every way to disconnect

    @Test
    void disconnectingNowWhileSending() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        await("some of it", () -> text(theirs).length() > 40);
        assertEquals("$8007", driver.disconnectNow(""));
        await("the end", () -> count(heard, "down") == 1 && count(theirs, "down") == 1);
        assertTrue(text(theirs).length() < LONG_TEXT.length() / 2);

        // The other modem still sends for a moment after it says that the link is over.
        Thread.sleep(1_500);
        linkUp();
        driver.sendText(LONG_TEXT);
        assertEquals("de N0AAA SK + $8007", driver.disconnectNow("de N0AAA SK"));
        await("the end", () -> count(heard, "down") == 2 && count(theirs, "down") == 2);
        assertTrue(text(theirs).endsWith("de N0AAA SK\r"));
    }

    @Test
    void disconnectingNowWhileReceiving() throws Exception {
        withPk232();
        connect();
        beCalled();
        modem.sent();
        assertEquals("$8088", driver.disconnectNow(""));
        assertEquals(List.of("8088"), modem.sent());
        await("the end", () -> count(heard, "down") == 1 && count(theirs, "down") == 1);

        // Only the sending end can say goodbye.
        beCalled();
        modem.sent();
        assertEquals("$8087, then de N0AAA SK + $8007", driver.disconnectNow("de N0AAA SK"));
        await("the end", () -> count(heard, "down") == 2 && count(theirs, "down") == 2);
        assertEquals(List.of("8087", "text de N0AAA SK\r", "8007"), modem.sent());
        assertTrue(text(theirs).endsWith("de N0AAA SK\r"));
    }

    /** "Disconnect now" must get the user out, also when the link can't be taken. */
    @Test
    void theHarderWayOut() throws Exception {
        modem.ignores(0x87);
        withPtc();
        connect();
        beCalled();
        modem.sent();
        driver.disconnectNow("bye");
        await("the end", () -> count(heard, "down") == 1);
        assertEquals(List.of("8087", "8088"), modem.sent());
        await("the note", () -> isLogged("Still linked and receiving"));
        assertEquals("", text(theirs));
    }

    @Test
    void whatNeedsALink() throws Exception {
        connect();
        assertThrows(IOException.class, () -> driver.sendText("no"));
        assertThrows(IOException.class, () -> driver.sendThenChangeover(""));
        assertThrows(IOException.class, () -> driver.sendThenDisconnect(""));
        assertThrows(IOException.class, () -> driver.disconnectNow(""));
        assertThrows(IOException.class, driver::changeoverNow);
        assertThrows(IOException.class, driver::seize);
        assertEquals(List.of(), modem.sent());
    }

    // ---- abort

    @Test
    void anAbortEndsALink() throws Exception {
        withPtc();
        connect();
        linkUp();
        List<String> told = new ArrayList<>();
        assertTrue(driver.abort(AbortWhat.LINK, progress(told)));
        assertEquals(List.of("attempted"), told);
        assertFalse(modem.onTheAir());
        assertEquals(List.of("8019 N0BBB", "8006"), modem.sent());
        assertEquals(1, count(heard, "down"));
        // Again, with nothing left to end.
        assertTrue(driver.abort(AbortWhat.LINK, progress(told)));
        Thread.sleep(300);
        assertEquals(1, count(heard, "down"));
    }

    /**
     * The case that matters most: conditions are bad, no block gets through, and so the modem doesn't take the text out
     * of its input. The abort is behind that text.
     */
    @Test
    void anAbortGoesPastTextThatIsStuck() throws Exception {
        withPtc();
        connect();
        linkUp();
        modem.jam(true);
        driver.sendText(LONG_TEXT);
        awaitFullModem();
        long started = System.nanoTime();
        assertTrue(abort(driver, AbortWhat.LINK));
        assertTrue(millisSince(started) < 3_000);
        assertFalse(modem.onTheAir());
        assertEquals(1, modem.cleared);
        assertTrue(isLogged("clear the modem's input: Abort"));
        assertEquals(0, modem.textWaiting());
        assertEquals(1, count(heard, "down"));
    }

    /** If the modem carries it out at once, whatever is in front of it, that is fine too. */
    @Test
    void aModemThatDoesTheUrgentThingsAtOnce() throws Exception {
        modem.immediate();
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        await("some of it", () -> text(theirs).length() > 40);
        modem.jam(true);
        awaitFullModem();
        other.seize();
        await("the seize", () -> role(heard) == Role.IRS && role(theirs) == Role.ISS);
        modem.jam(false);
        assertEquals("$8087", driver.seize());
        assertEquals(0, modem.cleared);
        await("the rest", () -> text(theirs).length() == LONG_TEXT.length() + 1);
        assertEquals(LONG_TEXT + "\r", text(theirs));
        assertTrue(abort(driver, AbortWhat.LINK));
        assertFalse(modem.onTheAir());
    }

    /** An action that waits for the modem gives way, instead of making the abort wait. */
    @Test
    void anAbortInterruptsAnAction() throws Exception {
        withPtc();
        connect();
        linkUp();
        modem.jam(true);
        driver.sendText(LONG_TEXT);
        awaitFullModem();
        AtomicReference<String> said = new AtomicReference<>();
        // It is behind the text, so it waits.
        Thread waiting = new Thread(() -> {
            try {
                driver.setTransmitInhibit(true);
            } catch (IOException | InterruptedException e) {
                said.set(e.getMessage());
            }
        });
        waiting.start();
        Thread.sleep(200);
        assertTrue(abort(driver, AbortWhat.LINK));
        waiting.join(5_000);
        assertEquals("stopped by Abort.", said.get());
        assertFalse(modem.onTheAir());
        assertFalse(driver.transmitInhibited());
    }

    @Test
    void anAbortTheModemDoesNotTake() throws Exception {
        modem.ignores(0x06);
        withPtc();
        connect();
        linkUp();
        List<String> told = new ArrayList<>();
        assertFalse(driver.abort(AbortWhat.LINK, progress(told)));
        assertEquals(6, told.stream().filter("attempted"::equals).count());
        assertEquals(5, told.stream().filter("retrying"::equals).count());
        assertTrue(modem.onTheAir());
        assertEquals(List.of(), heard.only("down"));
    }

    // ---- FEC

    /** What goes out on the air from now on. */
    private List<String> onAir() {
        List<String> said = new CopyOnWriteArrayList<>();
        air[1].listen(message -> {
            String[] part = message.split("\t", -1);
            if (part[0].equals("FEC")) {
                said.add(new String(HexFormat.of().parseHex(part[3]), StandardCharsets.ISO_8859_1));
            }
        });
        return said;
    }

    @Test
    void sendsFecAndSaysWhenItIsOver() throws Exception {
        connect();
        List<String> onAir = onAir();
        assertEquals("$801C + 6 char(s) + $8007", driver.sendFec("CQ CQ", NORMAL));
        assertEquals(Mode.FEC, driver.linkState().mode());
        await("the end", () -> count(heard, "fec") == 1);
        assertEquals("CQ CQ\r", String.join("", onAir));
        assertEquals(List.of("80F6 0", "80F7 2", "801C", "text CQ CQ\r", "8007"), modem.sent());
        assertEquals(Mode.STANDBY, driver.linkState().mode());
        assertFalse(modem.onTheAir());

        onAir.clear();
        driver.sendFec(LONG_TEXT, Fec.pactor1(200, 5));
        assertEquals("P-I 200", driver.linkState().speed().label());
        assertThrows(IOException.class, () -> driver.sendFec("no", NORMAL));
        await("the end", () -> count(heard, "fec") == 2);
        assertEquals(LONG_TEXT + "\r", String.join("", onAir));
        assertEquals(List.of("80F6 1", "80F7 5"), modem.sent().subList(0, 2));
        assertEquals(List.of(), heard.only("down", "up", "call"));
        assertThrows(IOException.class, () -> driver.sendFec("no", Fec.pactor1(100, 1)));
        assertThrows(IOException.class, () -> driver.sendFec("no", new Fec(2, 100, Fec.Cycle.SHORT, 2)));
    }

    /** By the example in E2005 (4.8) it says something else than by the table. And the report can be missing. */
    @Test
    void theStartOfFecIsRecognized() throws Exception {
        modem.fecStatus(0x12);
        connect();
        driver.sendFec("one", NORMAL);
        await("the end", () -> count(heard, "fec") == 1);
        modem.lose(0x7A);
        driver.sendFec("two", NORMAL);
        assertTrue(isLogged("the light for transmitting is on"));
        await("the end", () -> count(heard, "fec") == 2);
        assertTrue(modem.sent().contains("text two\r"));
    }

    /** Text without that would be left in the modem, and go out with the next link. */
    @Test
    void fecThatDoesNotStart() throws Exception {
        modem.ignores(0x1C);
        connect();
        assertEquals("The DXP38 didn't start sending FEC.",
                assertThrows(IOException.class, () -> driver.sendFec("no", NORMAL)).getMessage());
        assertEquals(List.of("80F6 0", "80F7 2", "801C", "8006"), modem.sent());
        assertEquals(List.of(), heard.only("fec"));
        assertEquals(Mode.STANDBY, driver.linkState().mode());
    }

    @Test
    void anAbortStopsFec() throws Exception {
        connect();
        List<String> onAir = onAir();
        driver.sendFec(LONG_TEXT, Fec.pactor1(100, 5));
        await("some of it", () -> onAir.size() > 1);
        assertTrue(abort(driver, AbortWhat.FEC));
        assertFalse(modem.onTheAir());
        assertEquals(1, count(heard, "fec"));
        // And it can send again, without anything of the old text.
        Thread.sleep(200);
        onAir.clear();
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> count(heard, "fec") == 2);
        assertEquals("CQ\r", String.join("", onAir));
        assertEquals(List.of(), heard.only("down", "call"));
    }

    /** Nothing would ever stop it otherwise. */
    @Test
    void fecThatTheModemDoesNotEnd() throws Exception {
        modem.ignores(0x07);
        connect();
        driver.sendFec("CQ", NORMAL);
        long started = System.nanoTime();
        await("the end", () -> count(heard, "fec") == 1);
        assertTrue(millisSince(started) > 28_000);
        assertFalse(modem.onTheAir());
        assertTrue(isLogged("This should have ended long ago"));
    }

    // ---- reports that are missing

    @Test
    void theEndOfALinkIsNotReported() throws Exception {
        withPtc();
        connect();
        linkUp();
        modem.lose(0x23);
        driver.sendThenDisconnect("bye");
        await("the end", () -> count(heard, "down") == 1);
        assertEquals("down the modem is back in standby", heard.only("down").getFirst());
        // Not even that. Then its lights show it, once they have shown the link.
        Thread.sleep(1_500);
        linkUp();
        Thread.sleep(5_500);
        modem.lose(0x23);
        modem.lose(0x7A);
        assertTrue(abort(other, AbortWhat.LINK));
        air[1].send("DISC\tN0BBB\tN0AAA\t");
        await("the end", () -> count(heard, "down") == 2);
        assertEquals("down the modem's standby light is on", heard.only("down").getLast());
    }

    @Test
    void theStartOfALinkIsNotReported() throws Exception {
        withPtc();
        connect();
        modem.lose(0x2B);
        driver.call("N0BBB", false);
        await("the link", () -> count(heard, "up") == 1);
        assertEquals("up N0BBB", heard.only("up").getFirst());
        assertTrue(isLogged("The lights ($807D) say something else"));
        await("the role", () -> role(heard) == Role.ISS);
        driver.sendText("it works");
        await("the text", () -> text(theirs).equals("it works\r"));
    }

    @Test
    void theOtherStationDisappears() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        other.close(false);
        await("the end", () -> count(heard, "down") == 1);
        assertEquals("down the link failed", heard.only("down").getFirst());
        await("an empty modem", () -> modem.textWaiting() == 0);
        modem.sent();
        driver.sendFec("CQ", NORMAL);
        await("the end", () -> count(heard, "fec") == 1);
        assertTrue(modem.sent().contains("text CQ\r"));
    }

    // ---- disconnecting in the middle of something

    @Test
    void closingEndsWhatIsOnTheAir() throws Exception {
        withPtc();
        connect();
        linkUp();
        modem.jam(true);
        driver.sendText(LONG_TEXT);
        awaitFullModem();
        long started = System.nanoTime();
        driver.close(true);
        // The program gives it 6 s when it ends.
        assertTrue(millisSince(started) < 4_000);
        modem.jam(false);
        assertFalse(modem.onTheAir());
        assertFalse(modem.isOn(0x52));
        assertEquals(List.of(), heard.only("down", "lost"));

        connect();
        driver.call("N0XXX", false);
        driver.close(false);
        assertFalse(modem.onTheAir());

        connect();
        driver.sendFec(LONG_TEXT, NORMAL);
        driver.close(false);
        assertFalse(modem.onTheAir());
        assertEquals(List.of(), heard.only("fec", "call"));
    }

    @Test
    void closingADeadModemDoesNotTakeLong() throws Exception {
        withPtc();
        connect();
        linkUp();
        driver.sendText(LONG_TEXT);
        modem.switchOff();
        long started = System.nanoTime();
        driver.close(true);
        assertTrue(millisSince(started) < 5_000);
        assertFalse(modem.isOpen());
        assertTrue(isLogged("may not be left as it should be"));
    }

    // ---- the rest

    @Test
    void blocksTransmitting() throws Exception {
        withPtc();
        connect();
        driver.setTransmitInhibit(true);
        assertTrue(driver.transmitInhibited());
        assertEquals(List.of("80CA"), modem.sent());
        driver.call("N0BBB", false);
        await("the end", () -> count(heard, "call") == 1);
        assertEquals(List.of(), theirs.only("up"));
        driver.setTransmitInhibit(false);
        assertFalse(driver.transmitInhibited());
        driver.setTransmitInhibit(true);
        driver.close(false);
        assertTrue(modem.isOn(0xDA), "the next program can transmit");
    }

    @Test
    void typedCommands() throws Exception {
        connect();
        driver.sendTyped(List.of(" 80a0 $8077 "));
        assertEquals(List.of("80A0", "8077"), modem.sent());
        for (String refused : List.of("8009", "800F", "8001", "8096 8001 8080 8000 8000", "8012 8000", "", "80F6")) {
            assertThrows(IOException.class, () -> driver.sendTyped(List.of(refused)), refused);
        }
        assertThrows(IOException.class, () -> driver.macroCommand("80A0"));
        assertEquals(List.of(), modem.sent());
        assertEquals(false, driver.mailboxOn());
        assertFalse(driver.setParameter("anything", "1"));
    }

    /** The two stations of the test rig may both have one. */
    @Test
    void twoOfThem() throws Exception {
        SimDxp38 theirModem = new SimDxp38(air[1]);
        other = new Dxp38Modem().driver(theirContext(folder, theirModem));
        drivers.add(other);
        options.set(Dxp38Modem.PORT.port, "COM5");
        assertTrue(other.open(OwnCalls.onlyPactor("N0BBB"), options, prompts, theirs).connected());
        connect();
        linkUp();
        chat(driver, heard, other, theirs);
        assertEquals(List.of(), theirModem.wrong);
        assertEquals(List.of(), heard.only("lost"));
        assertEquals(List.of(), theirs.only("lost"));
    }
}
