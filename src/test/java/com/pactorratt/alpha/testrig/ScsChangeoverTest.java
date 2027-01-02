package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.dragon.DragonModem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.modem.ptc2ex.Ptc2exModem;
import com.pactorratt.alpha.modem.ptc2pro.Ptc2proModem;
import com.pactorratt.alpha.modem.ptc2usb.Ptc2usbModem;
import com.pactorratt.alpha.modem.ptc3usb.Ptc3usbModem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Both stations hand over or take the link at nearly the same moment, as on a real PTC-II and PTC-IIe on 2026-12-30. All
 * seven drivers, since each is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class ScsChangeoverTest {

    private enum Kind {
        PTC2(new Ptc2Modem(), "A"),
        PTC2E(new Ptc2eModem(), "C"),
        PTC2EX(new Ptc2exModem(), "D"),
        PTC2PRO(new Ptc2proModem(), "B"),
        PTC2USB(new Ptc2usbModem(), "E"),
        PTC3USB(new Ptc3usbModem(), "L"),
        DRAGON(new DragonModem(), "H");

        private final ModemType type;
        private final String letter;

        Kind(ModemType type, String letter) {
            this.type = type;
            this.letter = letter;
        }
    }

    /** Longer than the driver waits between two looks at what is left. */
    private static final int A_WHILE_MS = 2_500;
    /** More than goes out at once. */
    private static final String TEXT = "0123456789".repeat(10);

    @TempDir
    Path folder;
    private final RecordingListener heard = new RecordingListener();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor();
    /** What the other station got. */
    private final StringBuffer got = new StringBuffer();
    /** How often it was handed the link. */
    private volatile int turns;
    private SimAir other;
    private SimPtc2 modem;
    private ModemDriver driver;

    /** The other station has called this one, and handed over. */
    private void link(Kind kind) throws Exception {
        SimAir[] air = SimAir.pair();
        other = air[1];
        SimDragon dragon = kind == Kind.DRAGON ? new SimDragon(air[0]) : null;
        modem = dragon != null ? dragon.inside : kind == Kind.PTC2 ? new SimPtc2(air[0]) : new SimPtc2(air[0]).model(kind.letter);
        TestLink port = dragon != null ? dragon : modem;
        driver = kind.type.driver(new DriverContext(new DebugLog(folder), folder, () -> port, null, note -> {
        }));
        var result = driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(true), heard);
        assertTrue(result.connected(), result.message());
        other.listen(this::hear);
        other("CALL");
        await(() -> heard.only("up").equals(List.of("up N0BBB")));
        clock.scheduleAtFixedRate(() -> other("HERE"), 500, 500, TimeUnit.MILLISECONDS);
        other("OVER");
        await(() -> role() == Role.ISS);
        modem.commands.clear();
    }

    private void other(String does) {
        other.send(does + "\tN0BBB\tN0AAA\t\t1");
    }

    private void hear(String message) {
        String[] part = message.split("\t", -1);
        if (part[0].equals("DATA")) {
            got.append(new String(HexFormat.of().parseHex(part[3]), StandardCharsets.ISO_8859_1));
        } else if (part[0].equals("OVER")) {
            turns++;
        }
    }

    private Role role() {
        return heard.states.isEmpty() ? null : heard.states.getLast().role();
    }

    @AfterEach
    void close() {
        modem.sendsNothing = false;
        driver.close(false);
        clock.shutdownNow();
        assertEquals(List.of(), modem.wrong);
    }

    private void staysWithUs() throws InterruptedException {
        int before = turns;
        other("OVER");
        await(() -> role() == Role.ISS);
        Thread.sleep(A_WHILE_MS);
        assertEquals(Role.ISS, role());
        assertEquals(before, turns);
    }

    // ----

    @ParameterizedTest
    @EnumSource
    void aNormalOneIsLeftAlone(Kind kind) throws Exception {
        link(kind);
        driver.sendThenChangeover(TEXT);
        await(() -> role() == Role.IRS);
        Thread.sleep(A_WHILE_MS);
        assertEquals(List.of("text 101", "%Q"), modem.commands);
        assertEquals(TEXT + "\r", got.toString());
        staysWithUs();
        assertEquals(List.of("text 101", "%Q"), modem.commands);
    }

    /** What was behind the text is still there, and would hand the link back. */
    @ParameterizedTest
    @EnumSource
    void oneTheOtherStationWasFasterThanIsTakenOut(Kind kind) throws Exception {
        link(kind);
        driver.sendText(TEXT);
        await(() -> got.toString().equals(TEXT + "\r"));
        modem.sendsNothing = true;
        driver.sendThenChangeover("");
        other("SEIZE");
        await(() -> modem.commands.equals(List.of("text 101", "%Q", "%C")));
        modem.sendsNothing = false;
        assertEquals(Role.IRS, role());
        staysWithUs();
        assertEquals(List.of("text 101", "%Q", "%C"), modem.commands);
    }

    @ParameterizedTest
    @EnumSource
    void soIsOneAfterTheTextWasThrownAway(Kind kind) throws Exception {
        link(kind);
        modem.sendsNothing = true;
        driver.sendText(TEXT);
        driver.changeoverNow();
        other("SEIZE");
        await(() -> modem.commands.equals(List.of("text 101", "%C", "%Q", "%C")));
        modem.sendsNothing = false;
        staysWithUs();
        assertEquals("", got.toString());
    }

    /** Also when the modem says that only one item is left, because the rest was on its way. */
    @ParameterizedTest
    @EnumSource
    void textThatWasCutOffIsNeverThrownAway(Kind kind) throws Exception {
        link(kind);
        driver.sendThenChangeover(TEXT);
        await(() -> !got.isEmpty());
        modem.sendsNothing = true;
        other("SEIZE");
        await(() -> role() == Role.IRS);
        Thread.sleep(A_WHILE_MS);
        assertTrue(got.length() < TEXT.length(), "Too late to cut it off");
        modem.sendsNothing = false;
        other("OVER");
        await(() -> turns == 1);
        assertEquals(TEXT + "\r", got.toString());
        assertEquals(List.of("text 101", "%Q"), modem.commands);
    }

    /**
     * At its next turn the modem's buffer is empty before the status shows that it sends. What is on its way then isn't
     * confirmed yet. Counting it as confirmed made the next text look finished too early (real PTCs, 2027-01-01).
     */
    @ParameterizedTest
    @EnumSource
    void norWhenItIsCutOffTwice(Kind kind) throws Exception {
        link(kind);
        modem.showsTurnLateMs = 1_500;
        for (int i = 1; i <= 2; i++) {
            int before = got.length();
            driver.sendThenChangeover(TEXT);
            await(() -> got.length() > before);
            modem.sendsNothing = true;
            other("SEIZE");
            await(() -> role() == Role.IRS);
            Thread.sleep(A_WHILE_MS);
            assertTrue(got.length() < before + TEXT.length(), "Too late to cut it off");
            modem.sendsNothing = false;
            other("OVER");
            int turn = i;
            await(() -> turns == turn);
            await(() -> role() == Role.IRS);
            assertEquals((TEXT + "\r").repeat(i), got.toString());
            other("OVER");
            await(() -> role() == Role.ISS);
        }
        assertEquals(List.of("text 101", "%Q", "text 101", "%Q"), modem.commands);
    }

    /** Typed ahead, after the text before the changeover was thrown away. */
    @ParameterizedTest
    @EnumSource
    void neitherIsTextFromAfterIt(Kind kind) throws Exception {
        link(kind);
        modem.sendsNothing = true;
        driver.changeoverNow();
        driver.sendText("MORE");
        other("SEIZE");
        await(() -> role() == Role.IRS);
        Thread.sleep(A_WHILE_MS);
        assertEquals(List.of("%C", "%Q", "text 5"), modem.commands);
        modem.sendsNothing = false;
    }

    @ParameterizedTest
    @EnumSource
    void aDisconnectIsNotTakenOutWithIt(Kind kind) throws Exception {
        link(kind);
        modem.sendsNothing = true;
        driver.sendThenChangeover("");
        driver.sendThenDisconnect("");
        other("SEIZE");
        await(() -> role() == Role.IRS);
        Thread.sleep(A_WHILE_MS);
        assertEquals(List.of("%Q", "D"), modem.commands);
        modem.sendsNothing = false;
    }

    @ParameterizedTest
    @EnumSource
    void oneThatWasHandedStraightBackIsRepeated(Kind kind) throws Exception {
        link(kind);
        modem.comesStraightBack = 1;
        driver.sendThenChangeover("");
        await(() -> turns == 1);
        assertFalse(modem.commands.size() > 1, "Too early");
        await(() -> turns == 2);
        await(() -> role() == Role.IRS);
        assertEquals(List.of("%Q", "%Q"), modem.commands);
        Thread.sleep(A_WHILE_MS);
        assertEquals(List.of("%Q", "%Q"), modem.commands);
    }

    /** Whoever waits for the link has to hear that it is back. */
    @ParameterizedTest
    @EnumSource
    void afterThreeTimesItCountsAsBack(Kind kind) throws Exception {
        link(kind);
        modem.comesStraightBack = 9;
        driver.sendThenChangeover("");
        await(() -> turns == 1);
        int seen = heard.states.size();
        await(() -> turns == 3);
        await(() -> {
            List<Role> since = heard.states.stream().skip(seen).map(LinkState::role).toList();
            return since.contains(Role.IRS) && since.getLast() == Role.ISS;
        });
        Thread.sleep(A_WHILE_MS);
        assertEquals(List.of("%Q", "%Q", "%Q"), modem.commands);
        assertEquals(Role.ISS, role());
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 1_000 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 25 s");
    }
}
