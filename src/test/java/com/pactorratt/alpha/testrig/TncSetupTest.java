package com.pactorratt.alpha.testrig;

import static org.junit.jupiter.api.Assertions.assertNull;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.pk232.PdBugResults;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exactly what the PK-232 driver sends to connect and to close, in order, and what it asks on the way. Its settings are
 * in {@link Pk232SettingsTest}.
 */
@Execution(ExecutionMode.CONCURRENT)
class TncSetupTest {

    private static final int[] SUPPORTED = {0x95, 0x09, 0x13, 0xC2};
    private static final int[] UNKNOWN = {0x99, 0x01, 0x02, 0xC2};
    /** No Pactor. */
    private static final int[] REFUSED = {0x91, 0x08, 0x01, 0xC2};

    private static final List<String> REACH_AND_CHECK = List.of(
            "raw *", "cmd GG", "cmd GG",
            "raw AWLEN 8\\r", "raw PARITY 0\\r", "raw 8BITCONV ON\\r", "raw RESTART\\r", "raw *", "raw HOST ON\\r",
            "cmd GG",
            "cmd AE6", "cmd MM", "cmd MM", "cmd MM", "cmd MM");
    private static final String READ = "cmd settings read";
    /** On a TNC with factory settings. Each is read back, and at the end the callsign. */
    private static final List<String> SET_UP = List.of(READ, "cmd Mf{A}", READ, "cmd HPN", READ,
            "cmd PH1", READ, "cmd AA80", READ, "cmd UB10 Y", READ, "cmd Pt", "cmd XOY", READ);
    /** The callsign stays. */
    private static final List<String> PUT_BACK = List.of("cmd PH0", READ, "cmd AA0", READ, "cmd UB10 N", READ,
            "cmd HPY", READ, "cmd HON");

    @TempDir
    Path folder;
    private Path captureFile;

    /** Their first connect, with the PD bug check, is in {@link PdCheckTest}. */
    @BeforeEach
    void knownFirmware() throws Exception {
        for (String firmware : List.of("95 09 13 C2", "99 01 02 C2")) {
            new PdBugResults(folder).save(firmware, PdBugResults.Result.BUG);
        }
    }

    private ModemDriver driver(int[] fingerprint, CaptureLog capture) {
        SimTnc tnc = new SimTnc(SimAir.pair()[0], false, fingerprint);
        return new Pk232Modem().driver(new DriverContext(new DebugLog(folder), folder,
                () -> new RigLink(port -> tnc, capture), null, note -> {
        }));
    }

    private static OptionValues options() {
        OptionValues options = new OptionValues();
        options.set(Pk232Modem.PORT.port, "SIM");
        options.set(Pk232Modem.XMIT_ENABLE_ON_LAUNCH, true);
        return options;
    }

    private CaptureLog capture() throws Exception {
        captureFile = folder.resolve("capture.log");
        return new CaptureLog(captureFile);
    }

    private List<String> sent() throws Exception {
        return CaptureScript.of(Files.readString(captureFile), "N0AAA", "N0BBB");
    }

    @SafeVarargs
    private static List<String> join(List<String>... parts) {
        List<String> all = new ArrayList<>();
        for (List<String> part : parts) {
            all.addAll(part);
        }
        return all;
    }

    @Test
    void connectThenDisconnect() throws Exception {
        try (CaptureLog capture = capture()) {
            ModemDriver driver = driver(SUPPORTED, capture);
            RecordingPrompts prompts = new RecordingPrompts(false);
            assertEquals(OpenResult.connected("supported v7.1", "N0AAA"), driver.open(OwnCalls.onlyPactor("N0AAA"), options(), prompts, new RecordingListener()));
            assertTrue(driver.isOpen());
            capture.action("disconnect");
            driver.close(false);
            assertFalse(driver.isOpen());
            assertEquals(List.of(), prompts.said);
        }
        assertEquals(join(REACH_AND_CHECK, SET_UP, List.of("== disconnect"), PUT_BACK), sent());
    }

    @Test
    void programExitPutsTheSettingsBackToo() throws Exception {
        try (CaptureLog capture = capture()) {
            ModemDriver driver = driver(SUPPORTED, capture);
            driver.open(OwnCalls.onlyPactor("N0AAA"), options(), new RecordingPrompts(false), new RecordingListener());
            capture.action("exit");
            driver.close(true);
        }
        assertEquals(join(REACH_AND_CHECK, SET_UP, List.of("== exit"), PUT_BACK), sent());
    }

    @Test
    void unknownTncIsAskedAboutBeforeAnythingIsChanged() throws Exception {
        try (CaptureLog capture = capture()) {
            ModemDriver driver = driver(UNKNOWN, capture);
            RecordingPrompts prompts = new RecordingPrompts(true);
            prompts.onQuestion = () -> capture.action("asked");
            assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), options(), prompts, new RecordingListener()).connected());
            assertEquals(List.of("confirm Modem compatibility warning: Unknown modem fingerprint 99 01 02 C2"),
                    prompts.said);
            driver.close(false);
        }
        assertEquals(join(REACH_AND_CHECK, List.of("== asked"), SET_UP, PUT_BACK), sent());
    }

    @Test
    void sayingNoLeavesTheTncAsItWas() throws Exception {
        try (CaptureLog capture = capture()) {
            ModemDriver driver = driver(UNKNOWN, capture);
            assertEquals(OpenResult.cancelled(), driver.open(OwnCalls.onlyPactor("N0AAA"), options(), new RecordingPrompts(false), new RecordingListener()));
            assertTrue(driver.isOpen(), "open for a monitor window until it is closed");
            driver.close(false);
        }
        assertEquals(join(REACH_AND_CHECK, List.of("cmd HON")), sent());
    }

    @Test
    void firmwareWithoutPactorIsRefused() throws Exception {
        try (CaptureLog capture = capture()) {
            ModemDriver driver = driver(REFUSED, capture);
            assertEquals(OpenResult.Outcome.REFUSED, driver.open(OwnCalls.onlyPactor("N0AAA"), options(), new RecordingPrompts(true), new RecordingListener()).outcome());
            driver.close(false);
        }
        assertEquals(join(REACH_AND_CHECK, List.of("cmd HON")), sent());
    }

    @Test
    void needsAComPortFirst() {
        OptionValues options = options();
        assertNull(new Pk232Modem().notReady(options));
        options.set(Pk232Modem.PORT.port, " ");
        assertTrue(new Pk232Modem().notReady(options).contains("COM port"));
    }
}
