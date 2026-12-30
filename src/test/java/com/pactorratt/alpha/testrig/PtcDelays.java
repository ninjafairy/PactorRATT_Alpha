package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialPortService;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * Gives a real PTC-II or PTC-IIe what the tests over an audio cable need, and its own back afterwards: the delays, because one
 * of the owner's has {@code TXDELAY} 31 and {@code CSDELAY} 30, and no normal call works with those, and {@code CHOBELL} 0,
 * because the owner wants the bell off in every live test. The recordings were made with these values on the modem itself, so
 * they can't come from the init file. {@code liveTests.ps1} runs it.
 */
public final class PtcDelays {

    static final String FILE = "own-delays.txt";
    private static final Map<String, String> FOR_THE_CABLE = Map.of("TXDELAY", "4", "CSDELAY", "5", "CHOBELL", "0");
    /** Something no modem has, so that what it has now is shown as a difference. */
    private static final Map<String, String> NO_MODEM_HAS = Map.of("TXDELAY", "-1", "CSDELAY", "-1", "CHOBELL", "-1");

    /** @param args {@code set} or {@code back}, {@code ptc2} or {@code ptc2e}, the port, and a folder for the own values */
    public static void main(String[] args) throws Exception {
        boolean ptc2e = args[1].equals("ptc2e");
        OptionValues options = new OptionValues();
        options.set(ptc2e ? Ptc2eModem.PORT.port : Ptc2Modem.PORT.port, args[2]);
        boolean ok = run(args[0].equals("back"), ptc2e ? new Ptc2eModem() : new Ptc2Modem(), options, Path.of(args[3]), SerialPortService::new, new Said());
        System.exit(ok ? 0 : 1);
    }

    /** @return false when the modem didn't take the values. Then its own are still in the folder */
    static boolean run(boolean back, ModemType type, OptionValues options, Path folder, Supplier<ByteLink> ports, ModemPrompts prompts) throws Exception {
        Files.createDirectories(folder);
        Path own = folder.resolve(FILE);
        if (back && !Files.exists(own)) {
            System.out.println(type.name() + ": nothing to put back.");
            return true;
        }
        boolean ok;
        DebugLog log = new DebugLog(folder);
        log.setEnabled(true);
        try (SettingsVisit visit = type.visitSettings(new DriverContext(log, folder, ports, null, note -> { }), options, prompts)) {
            Map<String, String> before = ofTheModem(visit);
            if (!back) {
                // Before anything is changed. What is there already is from a run that was cut off, and right.
                Map<String, String> keep = new LinkedHashMap<>(before);
                if (Files.exists(own)) {
                    keep.putAll(load(own));
                }
                save(own, keep);
            }
            Map<String, String> wanted = back ? load(own) : FOR_THE_CABLE;
            List<Difference> refused = visit.restore(visit.differences(backup(wanted)));
            ok = refused.isEmpty() && visit.differences(backup(wanted)).isEmpty();
            System.out.println(visit.modem() + ": had " + new TreeMap<>(before) + ", " + (ok ? "has " : "DID NOT TAKE ") + new TreeMap<>(wanted));
        } finally {
            log.close();
        }
        if (ok && back) {
            Files.delete(own);
        }
        return ok;
    }

    private static Map<String, String> ofTheModem(SettingsVisit visit) throws IOException {
        Map<String, String> found = new LinkedHashMap<>();
        visit.differences(backup(NO_MODEM_HAS)).forEach(d -> found.put(d.key(), d.now()));
        if (found.size() != NO_MODEM_HAS.size()) {
            throw new IOException("The modem didn't show them all, only " + found);
        }
        return found;
    }

    private static SettingsBackup backup(Map<String, String> values) {
        return new SettingsBackup("", "", "", values);
    }

    private static void save(Path file, Map<String, String> values) throws IOException {
        Properties lines = new Properties();
        lines.putAll(values);
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            lines.store(out, "The modem's own, from before the tests");
        }
    }

    private static Map<String, String> load(Path file) throws IOException {
        Properties lines = new Properties();
        try (var in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            lines.load(in);
        }
        Map<String, String> values = new LinkedHashMap<>();
        lines.forEach((key, value) -> values.put((String) key, (String) value));
        return values;
    }

    /** Nobody is there to answer, so every question gets a no. */
    private static final class Said implements ModemPrompts {
        @Override
        public void tell(String title, String message) {
            System.out.println("  " + title + ": " + message);
        }

        @Override
        public void warn(String title, String message) {
            System.out.println("  " + title + ": " + message);
        }

        @Override
        public void notice(String title, String message, int seconds) {
            System.out.println("  " + title + ": " + message);
        }

        @Override
        public boolean confirm(String title, String intro, String command, String question) {
            System.out.println("  " + title + ": " + intro + question + " Answered no.");
            return false;
        }
    }

    private PtcDelays() {
    }
}
