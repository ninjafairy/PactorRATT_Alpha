package com.pactorratt.alpha.testrig;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What keeps a scripted station away from real radios. */
class StationSafetyTest {

    @TempDir
    Path folder;

    @Test
    void startsOnlyAsATestBuildInAMarkedFolder() throws IOException {
        assertNotNull(StationMain.refusal(folder, "multimodem-test", 5000), "no marker");
        Files.createFile(folder.resolve(StationMain.MARKER));
        assertNotNull(StationMain.refusal(folder, null, 5000), "not a test build");
        assertNotNull(StationMain.refusal(folder, "multimodem-test", null), "no control port");
        assertNull(StationMain.refusal(folder, "multimodem-test", 5000));
    }

    @Test
    void realPortsNeedTheCableOption() {
        assertThrows(IllegalArgumentException.class,
                () -> RunnerMain.parse(new String[] {"--port1", "COM5", "--port2", "COM6"}));
        assertNotNull(RunnerMain.parse(new String[] {"--port1", "COM5", "--port2", "COM6", "--cable"}));
    }

    @Test
    void simulatedRunsCantBecomeTheBaseline() {
        assertThrows(IllegalArgumentException.class,
                () -> RunnerMain.parse(new String[] {"--sim", "--save-baseline", "x"}));
    }
}
