package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * The callsigns that a real PK-232 or PK-900 had before the tests. The driver leaves the ones it sets in the TNC, and nobody
 * should be on the air as {@code N0AAA} later.
 *
 * @param own by the TNC's names for them
 */
record PkCallsigns(ModemType type, Path configDir, Map<String, String> own) {

    static final String PACKET = "MYCALL";
    static final String PACTOR = "MYPTCALL";

    /**
     * After the first connect with a new folder, which saved what the TNC had. Later ones find the callsigns of the tests.
     *
     * @return null when no connect got that far
     */
    static PkCallsigns before(ModemType type, Path configDir) throws IOException {
        List<SettingsBackup> backups = type.parameters(configDir, new OptionValues()).backups();
        return backups.isEmpty() ? null : new PkCallsigns(type, configDir, backups.getLast().values());
    }

    PkCallsigns {
        own = new TreeMap<>(own);
        own.keySet().retainAll(List.of(PACKET, PACTOR));
    }

    /** Once nothing else has the port. */
    void putBack(OptionValues options, Supplier<ByteLink> ports, ModemPrompts prompts) throws IOException, InterruptedException {
        DebugLog log = new DebugLog(configDir);
        log.setEnabled(true);
        try (SettingsVisit visit = type.visitSettings(new DriverContext(log, configDir, ports, null, note -> { }), options, prompts)) {
            SettingsBackup before = new SettingsBackup("", "", "", own);
            List<Difference> refused = visit.restore(visit.differences(before));
            if (!refused.isEmpty()) {
                throw new IOException("the TNC didn't take " + refused);
            }
        } finally {
            log.close();
        }
    }
}
