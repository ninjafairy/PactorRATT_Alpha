package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.pk232.Pk232ModemDriver;
import com.pactorratt.alpha.util.DebugLog;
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

/** Exactly what the PK-232 driver sends to connect and to close, in order, and what it asks on the way. */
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
    private static final List<String> SET_UP = List.of(
            "cmd HPN", "cmd EAN", "cmd PBY", "cmd PH0", "cmd WON", "cmd ML{A}", "cmd Mf{A}", "cmd AA80", "cmd Pt",
            "cmd UB10 ON", "cmd XOY",
            // The one line in a new config.ini, then the callsign read back.
            "cmd UB10 Y", "cmd ML");

    @TempDir
    Path folder;
    private Path captureFile;

    private Pk232ModemDriver driver(int[] fingerprint, CaptureLog capture) {
        SimTnc tnc = new SimTnc(SimAir.pair()[0], false, fingerprint);
        return new Pk232ModemDriver(new DriverContext(new DebugLog(folder), folder,
                () -> new RigLink(port -> tnc, capture), null, note -> {
        }));
    }

    private static AppConfig config() {
        AppConfig config = new AppConfig();
        config.setCallsign("N0AAA");
        config.setComPort("SIM");
        config.setWrapColumns(80);
        config.setXmitEnableOnLaunch(true);
        return config;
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
            Pk232ModemDriver driver = driver(SUPPORTED, capture);
            RecordingPrompts prompts = new RecordingPrompts(false);
            assertEquals(OpenResult.connected("supported v7.1", "N0AAA"), driver.open(config(), prompts, new RecordingListener()));
            assertTrue(driver.isOpen());
            capture.action("disconnect");
            driver.close(false);
            assertFalse(driver.isOpen());
            assertEquals(List.of(), prompts.said);
        }
        assertEquals(join(REACH_AND_CHECK, SET_UP, List.of("== disconnect", "cmd HON")), sent());
    }

    @Test
    void programExitAlsoTurnsUbit10Off() throws Exception {
        try (CaptureLog capture = capture()) {
            Pk232ModemDriver driver = driver(SUPPORTED, capture);
            driver.open(config(), new RecordingPrompts(false), new RecordingListener());
            capture.action("exit");
            driver.close(true);
        }
        assertEquals(join(REACH_AND_CHECK, SET_UP, List.of("== exit", "cmd UB10 N", "cmd HON")), sent());
    }

    @Test
    void unknownTncIsAskedAboutBeforeAnythingIsChanged() throws Exception {
        try (CaptureLog capture = capture()) {
            Pk232ModemDriver driver = driver(UNKNOWN, capture);
            RecordingPrompts prompts = new RecordingPrompts(true);
            prompts.onQuestion = () -> capture.action("asked");
            assertTrue(driver.open(config(), prompts, new RecordingListener()).connected());
            assertEquals(List.of("confirm TNC compatibility warning: Unknown TNC fingerprint 99 01 02 C2"),
                    prompts.said);
            driver.session().close();
        }
        assertEquals(join(REACH_AND_CHECK, List.of("== asked"), SET_UP), sent());
    }

    @Test
    void sayingNoLeavesTheTncAsItWas() throws Exception {
        try (CaptureLog capture = capture()) {
            Pk232ModemDriver driver = driver(UNKNOWN, capture);
            assertEquals(OpenResult.cancelled(), driver.open(config(), new RecordingPrompts(false), new RecordingListener()));
            assertTrue(driver.isOpen(), "open for a monitor window until it is closed");
            driver.close(false);
        }
        assertEquals(join(REACH_AND_CHECK, List.of("cmd HON")), sent());
    }

    @Test
    void firmwareWithoutPactorIsRefused() throws Exception {
        try (CaptureLog capture = capture()) {
            Pk232ModemDriver driver = driver(REFUSED, capture);
            assertEquals(OpenResult.Outcome.REFUSED, driver.open(config(), new RecordingPrompts(true), new RecordingListener()).outcome());
            driver.close(false);
        }
        assertEquals(join(REACH_AND_CHECK, List.of("cmd HON")), sent());
    }

    @Test
    void needsAComPortFirst() throws Exception {
        try (CaptureLog capture = capture()) {
            AppConfig config = config();
            assertEquals(null, driver(SUPPORTED, capture).notReady(config));
            config.setComPort(" ");
            assertTrue(driver(SUPPORTED, capture).notReady(config).contains("COM port"));
        }
    }
}
