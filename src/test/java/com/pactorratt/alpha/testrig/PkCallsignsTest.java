package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** After a test run, a real TNC has the callsigns of its owner again. */
class PkCallsignsTest {

    @TempDir
    Path folder;
    private final OptionValues options = new OptionValues();
    private final RecordingPrompts prompts = new RecordingPrompts(false);

    @Test
    void aPk232HasItsOwnAgain() throws Exception {
        options.set(Pk232Modem.PORT.port, "SIM");
        SimTnc tnc = new SimTnc(SimAir.pair()[0], false);
        tnc.settings.set("ML", "N0CALL-3");
        // As a new one, which shows "none".
        tnc.settings.set("Mf", "");
        comesBack(new Pk232Modem(), tnc, new OwnCalls("N0AAA", "N0AAA"));
    }

    @Test
    void aPk900HasItsOwnAgain() throws Exception {
        options.set(Pk900Modem.PORT.port, "SIM");
        SimTnc tnc = new SimTnc(SimAir.pair()[0], false, SimTnc.PK900_V7_1);
        tnc.settings.set("ML", "N0CALL/N0CALL-3");
        tnc.settings.set("Mf", "N0CALL/P");
        comesBack(new Pk900Modem(), tnc, new OwnCalls("N0AAA", "N0AAA"));
    }

    private void comesBack(ModemType type, SimTnc tnc, OwnCalls ofTheTest) throws Exception {
        Rig.knownFirmware(folder);
        Map<String, String> own = tnc.settings.all();
        assertNull(PkCallsigns.before(type, folder));
        for (int i = 0; i < 2; i++) {
            ModemDriver driver = type.driver(new DriverContext(new DebugLog(folder), folder, () -> tnc, null, note -> { }));
            assertTrue(driver.open(ofTheTest, options, prompts, new RecordingListener()).connected());
            driver.close(false);
        }
        assertEquals("N0AAA", tnc.settings.get("Mf"));
        PkCallsigns.before(type, folder).putBack(options, () -> tnc, prompts);
        assertEquals(own, tnc.settings.all());
        assertEquals(List.of(), prompts.warnings);
    }
}
