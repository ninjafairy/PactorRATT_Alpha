package com.pactorratt.alpha.testrig;

import com.google.gson.JsonParser;
import com.pactorratt.alpha.onair.ReportServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    /** Or a test would show up on the public list of who is on the air. */
    @Test
    void reportsOfAStationAreAlwaysMarkedAsSimulated() {
        assertEquals("127.0.0.1", StationMain.reports(null).address().getHost());
        assertTrue(StationMain.reports(null).simulated());
        assertTrue(StationMain.reports(ReportServer.PUBLIC.address().toString()).simulated());
        assertFalse(ReportServer.PUBLIC.simulated());
    }

    /** The rig's own server takes nothing that isn't marked, and passes nothing like that on. */
    @Test
    void theRigsServerKnowsTheFormat() throws IOException {
        String example = Files.readString(Path.of("docs/On_Air_Report_Format.md")).split("```json")[1].split("```")[0];
        String real = JsonParser.parseString(example).toString();
        assertEquals(List.of("it isn't marked as simulated"), ReportCatcher.wrong(real));
        String marked = real.replace("\"simulated\":false", "\"simulated\":true");
        assertEquals(List.of(), ReportCatcher.wrong(marked));
        for (String[] change : new String[][] {{"14089.5", "\"14089.5\""}, {"14089.5", "1.40895E4"}, {"DN22rn", ""},
                {"DN22rn", "DN22"}, {"\"level\":1", "\"level\":5"}, {"Listening", "Asleep"}, {"PK-232", "pk232"}, {"dipole", "<b>"}, {"T20:11:21Z", " 20:11"}}) {
            assertEquals(1, ReportCatcher.wrong(marked.replace(change[0], change[1])).size(), change[1]);
        }
        assertEquals(1, ReportCatcher.wrong(real.replace(",\"simulated\":false", "")).size());
        assertEquals(List.of("not a JSON object"), ReportCatcher.wrong("QRT"));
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
