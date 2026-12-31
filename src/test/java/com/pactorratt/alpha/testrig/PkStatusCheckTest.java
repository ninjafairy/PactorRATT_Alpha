package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every 15 seconds the driver asks the TNC what it is doing, because a message can get lost, and a TNC that is switched
 * off says nothing. Both drivers, since the PK-900's is a copy. These tests wait for the real intervals.
 */
@Execution(ExecutionMode.CONCURRENT)
class PkStatusCheckTest {

    private enum Tnc {
        PK232(new Pk232Modem(), List.of("95", "09", "13", "C2")),
        PK900(new Pk900Modem(), List.of("95", "09", "15", "E3"));

        private final ModemType type;
        private final List<String> fingerprint;

        Tnc(ModemType type, List<String> fingerprint) {
            this.type = type;
            this.fingerprint = fingerprint;
        }
    }

    /** What {@code OP} shows. The first character after the mode is the activity: 1 is phasing, 3 is idle. */
    private static final String STANDBY = "Pt0R1000";
    private static final String LISTENING = "PN1R1000";
    private static final String CALLING = "PG1S1000";
    private static final String LINKED = "PG3S1000";
    /** The TNC is being called. It takes a second or ten until {@code CONNECTED} comes. */
    private static final String ANSWERING = "PG6R2000";
    private static final String FEC = "PD4S1000";

    private static final int ONE_CHECK_MS = 17_000;
    private static final int FIVE_CHECKS_MS = 85_000;

    @TempDir
    Path folder;
    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(true);
    private Tnc kind;
    private ScriptedLink tnc;
    private ModemDriver driver;
    private SimSettings settings;
    private int memory;
    private volatile String state = STANDBY;
    /** It is switched off. */
    private volatile boolean silent;
    /** Of the driver itself. The link asks with {@code OP} too. */
    private final AtomicInteger statusChecks = new AtomicInteger();
    /** How many {@code OP} get no answer. */
    private volatile int lost;

    private void connect(Tnc which) throws Exception {
        kind = which;
        settings = which == Tnc.PK900 ? SimSettings.ofAPk900() : new SimSettings();
        Rig.knownFirmware(folder);
        tnc = new ScriptedLink(this::answer);
        driver = which.type.driver(new DriverContext(new DebugLog(folder), folder, () -> tnc, null, note -> {
            if (note.equals("status check")) {
                statusChecks.incrementAndGet();
            }
        }));
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, heard).connected());
        tnc.forget();
    }

    @AfterEach
    void close() {
        driver.close(true);
    }

    private byte[] answer(byte[] sent) {
        if (silent || sent.length < 4 || sent[0] != HostFrameCodec.SOH) {
            return null;
        }
        String command = text(sent);
        byte[] setting = settings.answer(command);
        if (setting != null) {
            return HostFrameCodec.encodeBlock(0x4F, setting);
        }
        if (command.equals("OP")) {
            return lost-- > 0 ? null : frame(0x4F, "OP" + state);
        }
        if (command.equals("MM")) {
            return frame(0x4F, "MM$" + kind.fingerprint.get(memory++ % 4));
        }
        state = command.startsWith("PG") ? CALLING : command.equals("PN") ? LISTENING
                : command.equals("Pt") || command.equals("RC") ? STANDBY : state;
        return frame(0x4F, command.substring(0, 2) + "\0");
    }

    private static byte[] frame(int ctl, String payload) {
        return HostFrameCodec.encodeBlock(ctl, payload.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String text(byte[] write) {
        int from = write[1] == HostFrameCodec.SOH ? 3 : 2;
        return new String(write, from, write.length - from - 1, StandardCharsets.ISO_8859_1);
    }

    /** Commands since the last {@link ScriptedLink#forget}, without the checks themselves. */
    private List<String> sent() {
        return tnc.written().stream().map(PkStatusCheckTest::text).filter(t -> !t.equals("OP") && !t.equals("GG")).toList();
    }

    private long checks() {
        return tnc.written().stream().map(PkStatusCheckTest::text).filter("OP"::equals).count();
    }

    private static void await(String what, int ms, BooleanSupplier until) throws InterruptedException {
        long started = System.nanoTime();
        while (!until.getAsBoolean() && System.nanoTime() - started < ms * 1_000_000L) {
            Thread.sleep(25);
        }
        assertTrue(until.getAsBoolean(), what);
    }

    // ---- messages that got lost

    /** The TNC gave up the call, and its {@code Timeout} never came. */
    @ParameterizedTest
    @EnumSource
    void aCallWhoseTimeoutWasLostEnds(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        driver.call("N0ZZZ", false);
        assertFalse(driver.setParameter("ADELAY", "7"), "it is calling");
        tnc.forget();
        state = STANDBY;
        await("the end of the call", ONE_CHECK_MS + 6000, () -> heard.only("call").equals(List.of("call failed")));
        await("Listen", 3000, () -> state.equals(LISTENING));
        assertEquals(List.of("PN"), sent());
        assertTrue(driver.setParameter("ADELAY", "7"));
        assertEquals(List.of(), prompts.warnings);
    }

    /** As long as the TNC calls, the call goes on. So does Listen when nothing is wrong. */
    @ParameterizedTest
    @EnumSource
    void whatIsAsItShouldBeIsLeftAlone(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        driver.call("N0ZZZ", false);
        tnc.forget();
        await("a check during the call", ONE_CHECK_MS, () -> checks() > 0);
        Thread.sleep(3000);
        assertEquals(List.of(), sent());
        assertEquals(List.of(), heard.only("call", "lost", "down"));
        // The timeout comes as usual.
        state = STANDBY;
        tnc.receive(frame(0x50, "Timeout\r\n"));
        await("Listen", 3000, () -> state.equals(LISTENING));
        tnc.forget();
        await("a check while listening", ONE_CHECK_MS, () -> checks() > 0);
        Thread.sleep(3000);
        assertEquals(List.of(), sent());
        assertEquals(List.of("call failed"), heard.only("call", "lost", "down"));
        assertEquals(List.of(), prompts.warnings);
    }

    /** {@code DISCONNECTED:} never came. */
    @ParameterizedTest
    @EnumSource
    void aLinkWhoseEndWasLostEnds(Tnc which) throws Exception {
        connect(which);
        state = LINKED;
        tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        await("the link", 3000, () -> heard.events.contains("up N0BBB"));
        state = STANDBY;
        await("its end", ONE_CHECK_MS + 6000, () -> heard.only("down").size() == 1);
        assertEquals(List.of(), heard.only("lost"));
    }

    @ParameterizedTest
    @EnumSource
    void listenThatWentOffComesBack(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        tnc.forget();
        state = STANDBY;
        await("Listen", ONE_CHECK_MS + 6000, () -> state.equals(LISTENING));
        assertEquals(List.of("PN"), sent());
    }

    // ---- transmitting that the program knows nothing of

    /** Said once, and nothing is stopped: it could be a link that the user wants. */
    @ParameterizedTest
    @EnumSource
    void unknownFecIsSaidOnce(Tnc which) throws Exception {
        connect(which);
        tnc.forget();
        state = FEC;
        await("the warning", FIVE_CHECKS_MS, () -> prompts.warnings.size() == 1);
        assertTrue(prompts.warnings.getFirst().startsWith("The modem is sending FEC, and PactorRATT doesn't know why."),
                prompts.warnings.getFirst());
        long before = checks();
        await("another check", ONE_CHECK_MS, () -> checks() > before);
        Thread.sleep(500);
        assertEquals(1, prompts.warnings.size());
        assertEquals(List.of(), sent());
    }

    /** The other station answered the call, and {@code CONNECTED} never came. */
    @ParameterizedTest
    @EnumSource
    void anUnknownLinkIsSaid(Tnc which) throws Exception {
        connect(which);
        driver.call("N0BBB", false);
        state = LINKED;
        await("the warning", FIVE_CHECKS_MS, () -> prompts.warnings.size() == 1);
        assertTrue(prompts.warnings.getFirst().startsWith("The modem is calling or linked"), prompts.warnings.getFirst());
    }

    /** On 2026-12-29 two checks fell into that gap, each in another link, and the program warned of an ordinary call. */
    @ParameterizedTest
    @EnumSource
    void linksThatAreJustComingAreNoReasonToWarn(Tnc which) throws Exception {
        connect(which);
        state = ANSWERING;
        for (int i = 1; i <= 6; i++) {
            int links = i;
            await("check " + i, ONE_CHECK_MS, () -> statusChecks.get() >= links);
            Thread.sleep(300);
            assertEquals(List.of(), prompts.warnings, "after check " + i);
            tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
            await("the link", 3000, () -> heard.only("up").size() == links);
            tnc.receive(frame(0x50, "DISCONNECTED: N0BBB\r\n"));
            await("its end", 3000, () -> heard.only("down").size() == links);
        }
    }

    /** A real one took 10 s over a cable, because the first blocks failed. A weak signal can take longer. */
    @ParameterizedTest
    @EnumSource
    void aLinkThatComesSlowlyIsNoReasonToWarn(Tnc which) throws Exception {
        connect(which);
        tnc.forget();
        state = ANSWERING;
        await("three checks", 3 * ONE_CHECK_MS, () -> statusChecks.get() >= 3);
        Thread.sleep(300);
        assertEquals(List.of(), prompts.warnings);
        tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        await("the link", 3000, () -> heard.events.contains("up N0BBB"));
        assertEquals(List.of(), sent().stream().filter(command -> !command.equals("TL")).toList());
    }

    // ---- a TNC that doesn't answer

    @ParameterizedTest
    @EnumSource
    void aTncThatIsSwitchedOffIsNoticed(Tnc which) throws Exception {
        connect(which);
        silent = true;
        await("the news", 40_000, () -> heard.only("lost").size() == 1);
        assertTrue(heard.only("lost").getFirst().contains("Is it switched on"), heard.only("lost").getFirst());
        assertFalse(driver.isOpen());
        assertFalse(tnc.isOpen());
        Thread.sleep(3000);
        assertEquals(1, heard.only("lost").size());
    }

    /** It may still hear, so it is told to stop. */
    @ParameterizedTest
    @EnumSource
    void aLinkedTncThatStopsAnsweringIsToldToStop(Tnc which) throws Exception {
        connect(which);
        state = LINKED;
        tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        await("the link", 3000, () -> heard.events.contains("up N0BBB"));
        tnc.forget();
        silent = true;
        await("the news", 50_000, () -> heard.only("lost").size() == 1);
        assertTrue(heard.only("lost").getFirst().contains("may still be transmitting"), heard.only("lost").getFirst());
        assertEquals(List.of("TC", "RC"), sent());
        assertFalse(tnc.isOpen());
    }

    @ParameterizedTest
    @EnumSource
    void anAnswerThatGotLostIsNoReasonToGiveUp(Tnc which) throws Exception {
        connect(which);
        tnc.forget();
        // The second check asks in another way first, and that is answered.
        lost = 2;
        await("the answers", 45_000, () -> lost < 0);
        assertEquals(List.of(), heard.only("lost"));
        assertTrue(driver.isOpen());
        assertTrue(driver.setParameter("ADELAY", "7"));
    }
}
