package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The owner's modems must get their own delays back after the live tests, whatever happens in between. */
class PtcDelaysTest {

    @TempDir
    Path folder;
    private SimPtc2 modem;
    private ModemType type;

    /** As on the owner's PTC-II. */
    private void start(String id) {
        boolean ptc2e = id.equals("ptc2e");
        modem = new SimPtc2(SimAir.pair()[0]).model(ptc2e ? "C" : "A");
        modem.set("TXDELAY", "31");
        modem.set("CSDELAY", "30");
        type = ptc2e ? new Ptc2eModem() : new Ptc2Modem();
    }

    private boolean run(boolean back) throws Exception {
        return PtcDelays.run(back, type, new OptionValues(), folder, () -> modem, new RecordingPrompts(false));
    }

    private Map<String, String> delays() {
        return Map.of("TXDELAY", modem.get("TXDELAY"), "CSDELAY", modem.get("CSDELAY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ptc2", "ptc2e"})
    void setAndBack(String id) throws Exception {
        start(id);
        Map<String, String> all = modem.settings();
        assertTrue(run(false));
        assertEquals(Map.of("TXDELAY", "4", "CSDELAY", "5"), delays());
        assertTrue(run(true));
        assertEquals(all, modem.settings());
        assertFalse(Files.exists(folder.resolve(PtcDelays.FILE)));
        // Again does no harm.
        assertTrue(run(true));
        assertEquals(all, modem.settings());
    }

    /** The run was cut off, so the modem still has 4 and 5 when the next one starts. */
    @ParameterizedTest
    @ValueSource(strings = {"ptc2", "ptc2e"})
    void aSecondSetKeepsTheOwnOnes(String id) throws Exception {
        start(id);
        assertTrue(run(false));
        assertTrue(run(false));
        assertTrue(run(true));
        assertEquals(Map.of("TXDELAY", "31", "CSDELAY", "30"), delays());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ptc2", "ptc2e"})
    void whenTheModemRefusesTheOwnOnesStayInTheFile(String id) throws Exception {
        start(id);
        assertTrue(run(false));
        modem.refused.add("TXDELAY");
        assertFalse(run(true));
        assertTrue(Files.exists(folder.resolve(PtcDelays.FILE)));
        modem.refused.clear();
        assertTrue(run(true));
        assertEquals(Map.of("TXDELAY", "31", "CSDELAY", "30"), delays());
    }
}
