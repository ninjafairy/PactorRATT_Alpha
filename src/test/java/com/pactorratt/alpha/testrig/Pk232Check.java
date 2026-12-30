package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialPortService;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Tries how the driver handles the settings of one real PK-232 or PK-900, with no other station: that it understands all
 * of them, that Host Mode really changes each, and that the TNC has its own back at the end, also after crashes. The callsigns
 * have to stay in it after each connection. It gets its own at the very end.
 * Nothing is transmitted. {@code testStations.ps1 -CheckPk232 COM13}
 *
 * <p>The debug log in the output folder has every command and answer, and {@code capture.log} every byte.
 */
public final class Pk232Check {

    private static final String RESTORE = "settings-backup-restore";
    /** Two values each, of which at least one isn't the TNC's own. */
    private static final Map<String, List<String>> OTHERS = new LinkedHashMap<>();

    static {
        String values = """
                MODEM=2,4 MARK=2100,2110 SPACE=2300,2310 ADELAY=9,1 AUDELAY=120,0 ARQTMO=250,30 UCMD_0=30,1 UCMD_1=30,1
                UCMD_2=9,0 UCMD_3=60,0 PTHUFF=1,0 ACRRTTY=255,0 ERRCHAR=$2A,$07
                AAB=ABCDEFGHIJKLMNOPQRSTUVWX,DE_N0AAA""";
        for (String line : values.split("\\s+")) {
            String[] part = line.split("=");
            OTHERS.put(part[0].replace('_', ' '), List.of(part[1].replace('_', ' ').split(",")));
        }
    }

    private final Path out;
    private final CaptureLog capture;
    private final ModemType type;
    private final Path files;
    private final OptionValues options = new OptionValues();
    /** What the driver sets. The slash may only be in the one for Pactor. */
    private final OwnCalls calls;
    private final List<String> warnings = new ArrayList<>();
    /** Says no to anything that needs the user. */
    private final ModemPrompts prompts = new ModemPrompts() {
        @Override
        public void tell(String title, String message) {
            say("  " + title + ": " + message.replace("\n", " "));
        }

        @Override
        public void warn(String title, String message) {
            warnings.add(message);
            tell(title, message);
        }

        @Override
        public void notice(String title, String message, int seconds) {
            tell(title, message);
        }

        @Override
        public boolean confirm(String title, String intro, String copyable, String question) {
            tell(title, intro + " " + question);
            return false;
        }
    };
    /** What happens on the air doesn't matter here. */
    private final ModemListener heard = (ModemListener) Proxy.newProxyInstance(ModemListener.class.getClassLoader(),
            new Class<?>[] {ModemListener.class}, (self, method, args) -> null);
    private final ByteLink simulated;
    private int failed;
    private DebugLog log;
    private ByteLink link;
    /** Null, or the port closes when this is sent. */
    private volatile String cutAt;

    private Pk232Check(String port, Path out, boolean pk900) throws IOException {
        type = pk900 ? new Pk900Modem() : new Pk232Modem();
        calls = new OwnCalls(pk900 ? "N0AAA/N0AAA-7" : "N0AAA-7", "N0AAA/P");
        this.out = out;
        files = Files.createDirectories(out.resolve("modems").resolve(type.folder()));
        capture = new CaptureLog(out.resolve(StationMain.CAPTURE));
        simulated = !port.startsWith(StationMain.SIM_PREFIX) ? null : pk900
                ? new SimTnc(SimAir.pair()[0], false, SimTnc.PK900_V7_1) : new SimTnc(SimAir.pair()[0], false);
        options.set(pk900 ? Pk900Modem.PORT.port : Pk232Modem.PORT.port, port);
        // Or the first connect tries the PD command.
        Rig.knownFirmware(out);
    }

    /** @param args the port, the output folder, and perhaps {@code --pk900} */
    public static void main(String[] args) throws Exception {
        Pk232Check check = new Pk232Check(args[0], Path.of(args[1]).toAbsolutePath(), List.of(args).contains("--pk900"));
        check.run();
        System.out.println(check.failed == 0 ? "All passed. Details in " + check.out
                : check.failed + " FAILED. Details in " + check.out);
        System.exit(check.failed == 0 ? 0 : 1);
    }

    private void run() throws Exception {
        init("");
        ModemDriver driver = open("1 connect");
        Map<String, String> before = ownNow();
        say("  its own settings: " + before);
        try {
            tryAll(driver, before);
        } finally {
            start("9 its own callsigns");
            PkCallsigns.before(type, out).own().forEach((name, value) -> say("  " + name + " " + value));
            new PkCallsigns(type, out, before).putBack(options, this::port, prompts);
            log.close();
        }
        compare(before);
    }

    /** @param before what the TNC had */
    private void tryAll(ModemDriver driver, Map<String, String> before) throws Exception {
        // What it should have from now on, whenever nothing is connected.
        Map<String, String> own = new TreeMap<>(before);
        own.put(PkCallsigns.PACKET, calls.callsign());
        own.put(PkCallsigns.PACTOR, calls.pactor());
        check("standby with Listen off", driver.linkState().mode() == LinkState.Mode.STANDBY);
        driver.setListen(true);
        check("Listen", driver.linkState().mode() == LinkState.Mode.LISTEN);
        everySetting(driver, own);
        close(driver);
        compare(own);

        init("ADELAY = 7\nPT200 = OFF\nUCMD 3 = 20");
        crash(open("3 with an init file, then a crash"));
        check("what to put back is known", Files.exists(files.resolve(RESTORE)));
        cut("4 cut off while that is put back", "OAD");
        cut("5 cut off while settings are set", "OPBN");
        init("");
        driver = open("6 after all that");
        same("the backup has the TNC's own settings", own, ownNow());
        String typed = "ADELAY 8 and UCMD 0 9, typed as in the Debug Monitor";
        say("  " + typed);
        driver.sendTyped(List.of("AD", "8"));
        driver.sendTyped(List.of("UC", "0 9"));
        Thread.sleep(500);
        Path file = log.logFile();
        close(driver);
        String after = Files.readString(file, StandardCharsets.UTF_8);
        after = after.substring(after.indexOf(typed));
        check("closing gave it its own back", after.contains("CMD AD" + own.get("ADELAY") + " ")
                && after.contains("CMD UC0 " + own.get("UCMD 0") + " "));
        compare(own);
        restore(own);
        check("no complaints: " + warnings, warnings.isEmpty());
    }

    // ---- what is tried

    private void everySetting(ModemDriver driver, Map<String, String> own) throws Exception {
        say("== 2 every setting the user can change");
        for (ModemParameter parameter : type.parameters(out, options).all()) {
            String key = parameter.key();
            if (!parameter.changeable()) {
                continue;
            }
            StringBuilder took = new StringBuilder();
            boolean ok = true;
            for (String value : OTHERS.getOrDefault(key, List.of("ON", "OFF"))) {
                try {
                    // It reads the setting back.
                    ok &= driver.setParameter(key, value);
                    took.append(' ').append(value).append(ok ? "" : " (not now)");
                } catch (IOException e) {
                    ok = false;
                    took.append(' ').append(value).append(": ").append(e.getMessage());
                }
            }
            check(key + " takes" + took + ", and its own " + own.get(key), driver.setParameter(key, null) && ok);
        }
    }

    /** Changes nearly all settings for good, and gets them back from the backup. */
    private void restore(Map<String, String> own) throws Exception {
        start("8 restoring a backup");
        SettingsBackup backup = type.parameters(out, options).backups().getFirst();
        same("the newest backup has the TNC's own settings", own, backup.values());
        try (SettingsVisit visit = visit()) {
            Map<String, String> other = new TreeMap<>();
            own.forEach((key, value) -> other.put(key, value.equals("ON") ? "OFF" : value.equals("OFF") ? "ON" : value));
            OTHERS.forEach((key, values) -> {
                String has = own.getOrDefault(key, "");
                // A PK-900 has some for each radio port, as 2/30.
                other.put(key, values.getFirst() + (has.contains("/") ? has.substring(has.indexOf('/')) : ""));
            });
            other.keySet().retainAll(own.keySet());
            // It isn't the settings' part to change how Host Mode reports, or which port is on.
            other.keySet().removeAll(List.of("HPOLL", "RADIO"));
            List<Difference> changes = visit.differences(new SettingsBackup("", "", "", other));
            List<Difference> refused = visit.restore(changes);
            check("changed " + (changes.size() - refused.size()) + " of " + changes.size() + " for good"
                    + (refused.isEmpty() ? "" : ", not taken: " + refused), refused.isEmpty());
        }
        try (SettingsVisit visit = visit()) {
            List<Difference> found = visit.differences(backup);
            check(found.size() + " differ from the backup now", found.size() > 15);
            List<Difference> refused = visit.restore(found);
            check("restored them" + (refused.isEmpty() ? "" : ", but not " + refused), refused.isEmpty());
        }
        log.close();
        compare(own);
    }

    /** Asks the TNC for all of them again. */
    private void compare(Map<String, String> own) throws Exception {
        start("7 everything is back");
        try (SettingsVisit visit = visit()) {
            List<Difference> found = visit.differences(new SettingsBackup("", "", "", own));
            check("all " + own.size() + " settings are its own again" + (found.isEmpty() ? "" : ", but not " + found),
                    found.isEmpty());
        }
        check("nothing left to put back", !Files.exists(files.resolve(RESTORE)));
        log.close();
    }

    private SettingsVisit visit() throws IOException, InterruptedException {
        return type.visitSettings(context(), options, prompts);
    }

    // ---- connections

    private void init(String settings) throws IOException {
        Files.writeString(files.resolve("init.ini"), "[INIT]\n" + settings + "\n");
    }

    private void start(String title) {
        log = new DebugLog(out.resolve(title.substring(0, 1)));
        log.setEnabled(true);
        say("== " + title);
    }

    private DriverContext context() {
        return new DriverContext(log, out, this::port, null, note -> {
        });
    }

    private ByteLink port() {
        ByteLink made = new RigLink(name -> simulated != null ? simulated : new SerialPortService(), capture);
        made.addByteListener((transmit, data, offset, length) -> {
            String text = cutAt;
            if (transmit && text != null
                    && new String(data, offset, length, StandardCharsets.ISO_8859_1).contains(text)) {
                cutAt = null;
                made.close();
            }
        });
        link = made;
        return made;
    }

    private ModemDriver open(String title) throws Exception {
        start(title);
        ModemDriver driver = type.driver(context());
        long started = System.nanoTime();
        OpenResult result = driver.open(calls, options, prompts, heard);
        check("connected in " + (System.nanoTime() - started) / 1_000_000 + " ms. " + result.message().replace("\n", " "),
                result.connected());
        if (!result.connected()) {
            driver.close(false);
            throw new IOException("Not connected, so the rest can't be tried.");
        }
        return driver;
    }

    private void close(ModemDriver driver) {
        long started = System.nanoTime();
        driver.close(false);
        say("  closed in " + (System.nanoTime() - started) / 1_000_000 + " ms");
        log.close();
    }

    /** As if the program had ended without closing. */
    private void crash(ModemDriver driver) throws InterruptedException {
        link.close();
        Thread.sleep(2_000);
        driver.close(false);
        log.close();
    }

    /** The port closes when this is sent, and the connect has to fail. */
    private void cut(String title, String at) throws Exception {
        start(title);
        cutAt = at;
        ModemDriver driver = type.driver(context());
        OpenResult result = driver.open(calls, options, prompts, heard);
        check("cut off at " + at + ": " + result.message().replace("\n", " "), cutAt == null && !result.connected());
        cutAt = null;
        driver.close(false);
        check("what to put back is still known", Files.exists(files.resolve(RESTORE)));
        log.close();
    }

    /** What the TNC had when the driver connected. */
    private Map<String, String> ownNow() throws IOException {
        return new TreeMap<>(type.parameters(out, options).backups().getFirst().values());
    }

    // ---- telling

    private void same(String what, Map<String, String> expected, Map<String, String> found) {
        List<String> differ = new ArrayList<>();
        expected.forEach((key, value) -> {
            if (!value.equals(found.get(key))) {
                differ.add(key + " " + value + ", not " + found.get(key));
            }
        });
        check(what + (differ.isEmpty() ? "" : ", but " + differ), differ.isEmpty());
    }

    private void check(String what, boolean ok) {
        if (!ok) {
            failed++;
        }
        say((ok ? "ok    " : "FAIL  ") + what);
    }

    private void say(String line) {
        System.out.println(line);
        log.info("CHECK " + line);
    }
}
