package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.hostmode.TncInitializer;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Exactly what connecting and exiting send, in order. Moving this code into a driver must not change it. */
class TncSetupTest {

    @TempDir
    Path folder;

    @Test
    void connectThenExit() throws Exception {
        AppConfig config = new AppConfig();
        config.setCallsign("N0AAA");
        config.setWrapColumns(80);
        config.setXmitEnableOnLaunch(true);
        Path file = folder.resolve("capture.log");
        SimTnc tnc = new SimTnc(SimAir.pair()[0], false);
        try (CaptureLog capture = new CaptureLog(file)) {
            TncInitializer init = new TncInitializer(new DebugLog(folder),
                    () -> new RigLink(port -> tnc, capture), null, null, null, null, null, folder);
            TncInitializer.InitResult result = init.connect(config);
            assertEquals(TncInitializer.Outcome.SUCCESS, result.outcome, result.message);
            assertEquals("supported v7.1", result.firmwareLabel);
            capture.action("exit");
            init.abort(result.session, true);
        }
        assertEquals(List.of(
                "raw *", "cmd GG", "cmd GG",
                "raw AWLEN 8\\r", "raw PARITY 0\\r", "raw 8BITCONV ON\\r", "raw RESTART\\r", "raw *", "raw HOST ON\\r",
                "cmd GG",
                "cmd AE6", "cmd MM", "cmd MM", "cmd MM", "cmd MM",
                "cmd HPN", "cmd EAN", "cmd PBY", "cmd PH0", "cmd WON", "cmd ML{A}", "cmd Mf{A}", "cmd AA80", "cmd Pt",
                "cmd UB10 ON", "cmd XOY",
                // The one line in a new config.ini.
                "cmd UB10 Y",
                "== exit", "cmd UB10 N", "cmd HON"),
                CaptureScript.of(Files.readString(file), "N0AAA", "N0BBB"));
    }
}
