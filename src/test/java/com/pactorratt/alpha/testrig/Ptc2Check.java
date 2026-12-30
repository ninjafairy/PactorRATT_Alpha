package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialPortService;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/**
 * Tries the PTC-II driver on one real modem, with no other station: connecting, settings, FEC, and calls that
 * nobody answers. {@code testStations.ps1 -CheckPtc2 COM13 -NoRadio}
 *
 * <p>FEC and calls transmit, so they are only tried with {@code -NoRadio}, which is the user's word that no radio
 * is connected. Without it, nothing that keys the transmitter is sent.
 *
 * <p>The debug log in the output folder has every command and answer, and {@code capture.log} every byte.
 */
public final class Ptc2Check {

    private static final int OWN_LEVEL = 100;
    /** From the init file. Not likely to be the modem's own. */
    private static final int INIT_SPEED = 111;
    /**
     * Other values than most modems have, for every setting that doesn't cut off the connection. The lock is on. Without
     * {@code CHOBELL}, because the owner wants the bell off in every live test.
     */
    private static final String AS_AFTER_A_RESET = """
            MYCALL=N0TEST, MYSELC=TEST, MYLEVEL=1, PTCHN=4, PSKAMPL=150, FSKAMPL=70, APOWER=50, EQUALIZE=1, TXDELAY=5,
            CSDELAY=7, CYCLE=1, LISTEN=5, CONTYPE=2, BOX=1, REMOTE=1, CMSG=0, CTEXT=#A test##of 3 lines #end, CWID=1 0,
            CWSPEED=160, CWWEIGHT=55, CWMONI=0, MARK=1500, SPACE=1300, TONES=1, AQRG=0, PHASE=5, MAXUP=6, MAXDOWN=8,
            MAXTRY=3, MAXSUM=25, MAXERR=70, MODE=1, RLE=0, UMLAUTS=1, PDUPLEX=1, PDTIMER=15, ARX=1, ACHECK=40, BC=0,
            ADDLF=0, BMSG=0, SQUELCH=50, USOS=1, NULL=0, LFIGNORE=1, LIN=80, HCR=1, BELL=0, MAIL=1, BRIGHTN=2,
            CTRLCHR=23, CHOCHR=26, BKCHR=26, QRTCHR=5, STATUS=1, TERM=4, SERBAUD=9600, LOCK=1
            """;

    private final Path out;
    private final String port;
    private final CaptureLog capture;
    private final ModemType type;
    private final ModemOption<Integer> pskLevel;
    private final ModemOption<Integer> fskLevel;
    private final Path files;
    private final OptionValues options = new OptionValues();
    private final List<String> events = new ArrayList<>();
    private final ByteLink simulated;
    private int failed;
    private long started;
    private DebugLog log;

    private Ptc2Check(String port, Path out, boolean ptc2e) throws IOException {
        type = ptc2e ? new Ptc2eModem() : new Ptc2Modem();
        pskLevel = ptc2e ? Ptc2eModem.PSK_LEVEL : Ptc2Modem.PSK_LEVEL;
        fskLevel = ptc2e ? Ptc2eModem.FSK_LEVEL : Ptc2Modem.FSK_LEVEL;
        files = out.resolve("modems").resolve(ptc2e ? "PTC-IIe" : "PTC-II");
        this.port = port;
        this.out = out;
        capture = new CaptureLog(out.resolve(StationMain.CAPTURE));
        simulated = port.startsWith(StationMain.SIM_PREFIX) ? new SimPtc2(SimAir.pair()[0]).model(ptc2e ? "C" : "A") : null;
        options.set(ptc2e ? Ptc2eModem.PORT.port : Ptc2Modem.PORT.port, port);
    }

    /** @param args the port, the output folder, and perhaps {@code --no-radio} and {@code --ptc2e} */
    public static void main(String[] args) throws Exception {
        List<String> more = List.of(args).subList(2, args.length);
        boolean mayTransmit = more.contains("--no-radio");
        if (!mayTransmit) {
            System.out.println("Nothing that transmits is tried. For that, disconnect the radio and add -NoRadio.");
        }
        Ptc2Check check = new Ptc2Check(args[0], Path.of(args[1]).toAbsolutePath(), more.contains("--ptc2e"));
        check.run(mayTransmit);
        System.out.println(check.failed == 0 ? "All passed. Details in " + check.out
                : check.failed + " FAILED. Details in " + check.out);
        System.exit(check.failed == 0 ? 0 : 1);
    }

    private void run(boolean mayTransmit) throws Exception {
        Map<String, String> before;
        Files.createDirectories(files);
        Files.writeString(files.resolve("init.ini"), "[INIT]\nCWSPEED = " + INIT_SPEED + "\n");
        try (Session first = new Session("1 connect")) {
            before = first.settings();
            check("the levels in the settings window are the modem's own",
                    ("" + type.modemsOwn(pskLevel)).equals(number(before.get("PSKAMPL")))
                            && ("" + type.modemsOwn(fskLevel)).equals(number(before.get("FSKAMPL"))));
            check("standby with Listen off", first.driver.linkState().mode() == LinkState.Mode.STANDBY);
            first.driver.setListen(true);
            check("Listen", first.driver.linkState().mode() == LinkState.Mode.LISTEN);
            if (mayTransmit) {
                transmit(first);
            }
        }
        crash();
        cutShort(before);
        locked();
        endless(mayTransmit);
        inHostmode(before);
        try (Session last = new Session("9 everything is back")) {
            Map<String, String> now = last.settings();
            before.forEach((name, value) -> check(name + ": " + value + " before, " + now.get(name) + " now",
                    value.equals(now.get(name)), true));
        }
        check("nothing left to put back", !Files.exists(files.resolve("settings-backup-restore")));
        check("the init file caused no complaints", WARNINGS.isEmpty());
        restore();
    }

    /** The modem's owner can have locked it. Then it shows no settings before it is opened. */
    private void locked() throws Exception {
        forGood("LOCK", "1");
        try (Session session = new Session("8 a modem that was locked before")) {
            check("it takes the user's callsign", session.callsign.equals("N0AAA"));
            Map<String, String> shown = session.settings();
            check("it shows its settings: TXDELAY is " + number(shown.get("TXDELAY")),
                    number(shown.get("TXDELAY")).matches("\\d+"));
        }
        check("it is locked again", forGood("LOCK", "0").equals("1"));
    }

    /**
     * Its owner can have switched the limit for calls off. PactorRATT takes the Cancel button away once a call should be
     * over, so it has to be.
     */
    private void endless(boolean mayTransmit) throws Exception {
        String own = forGood("MAXERR", "255");
        try (Session session = new Session("11 a modem that never gives up")) {
            if (mayTransmit) {
                long before = heard("call failed");
                session.driver.call("N0ZZZ", false);
                check("a call still ends by itself (up to " + type.noAnswerSeconds() + " s)",
                        session.await(type.noAnswerSeconds() + 30, () -> heard("call failed") == before + 1));
            }
        }
        check("its MAXERR is 255 again", forGood("MAXERR", own).equals("255"));
    }

    /**
     * Whether Hostmode changes two that it hadn't been tried with. It says OK to everything, so the next connect has to show it.
     * PactorRATT can't know what was typed right before a crash, so this puts them back itself.
     */
    private void inHostmode(Map<String, String> before) throws Exception {
        Map<String, String> other = Map.of("PDTIMER", number(before.get("PDTIMER")).equals("17") ? "18" : "17",
                "ARX", number(before.get("ARX")).equals("1") ? "0" : "1");
        Session typed = new Session("12 two settings typed in Hostmode, then a crash");
        for (Map.Entry<String, String> one : other.entrySet()) {
            typed.driver.sendTyped(List.of("#" + one.getKey() + " " + one.getValue()));
        }
        Thread.sleep(500);
        typed.crash();
        try (Session after = new Session("13 after that")) {
            Map<String, String> left = after.settings();
            other.forEach((key, value) ->
                    check("#" + key + " took effect in Hostmode: " + left.get(key), number(left.get(key)).equals(value)));
        }
        for (String key : other.keySet()) {
            forGood(key, number(before.get(key)));
        }
    }

    /** As if its owner had set it. @return what it was */
    private String forGood(String key, String value) throws Exception {
        log = new DebugLog(out.resolve("8"));
        log.setEnabled(true);
        try (SettingsVisit visit = visit()) {
            List<Difference> other = visit.differences(new SettingsBackup("", "", "", Map.of(key, value)));
            check(key + " " + value, visit.restore(other).isEmpty());
            return other.isEmpty() ? value : other.getFirst().now();
        } finally {
            log.close();
        }
    }

    private SettingsVisit visit() throws IOException, InterruptedException {
        return type.visitSettings(new DriverContext(log, out, () ->
                new RigLink(name -> simulated != null ? simulated : new SerialPortService(), capture), null, note -> {
                }), options, PROMPTS);
    }

    /** Changes nearly all settings for good, and gets them back from the backup. */
    private void restore() throws Exception {
        say("== 10 restoring a backup");
        SettingsBackup own = type.parameters(out, options).backups().getFirst();
        check("it has " + own.values().size() + " settings of a " + own.modem(), own.values().size() == 62);
        log = new DebugLog(out.resolve("10"));
        log.setEnabled(true);
        try (SettingsVisit visit = visit()) {
            check("nothing differs from it: " + visit.differences(own), visit.differences(own).isEmpty());
            Map<String, String> values = new TreeMap<>();
            for (String setting : AS_AFTER_A_RESET.strip().split("\\s*,\\s*")) {
                String[] part = setting.split("=", 2);
                values.put(part[0], part[1]);
            }
            List<Difference> other = visit.differences(new SettingsBackup("", "", "", values));
            List<Difference> refused = visit.restore(other);
            check("changed " + (other.size() - refused.size()) + " of " + other.size() + ", as a reset would"
                    + (refused.isEmpty() ? "" : ", not taken: " + refused), refused.isEmpty());
            refused = visit.restore(visit.differences(own));
            check("restored all of them" + (refused.isEmpty() ? "" : ", but not " + refused.stream().map(Difference::key).toList()),
                    refused.isEmpty() && visit.differences(own).isEmpty());
        }
        log.close();
    }

    private void transmit(Session first) throws Exception {
        first.fec("Pactor-I 100, twice", Fec.pactor1(100, 2));
        first.fec("Pactor-I 200, three times", Fec.pactor1(200, 3));
        first.fec("Pactor-II 100, short, once", new Fec(2, 100, Fec.Cycle.SHORT, 1));
        first.fec("Pactor-II 800, long, once", new Fec(2, 800, Fec.Cycle.LONG, 1));
        check("Listen again by itself after FEC", first.driver.linkState().mode() == LinkState.Mode.LISTEN);

        first.driver.sendFec("THE QUICK BROWN FOX ".repeat(40), Fec.pactor1(100, 5));
        Thread.sleep(3_000);
        long asked = System.nanoTime();
        check("abort during FEC", first.driver.abort(AbortWhat.FEC, NO_PROGRESS));
        say("  it took " + (System.nanoTime() - asked) / 1_000_000 + " ms");
        check("the end of FEC is reported", first.await(5, () -> heard("fec ended") == 5));
        // Also leaves the repeat count at the modem's usual 2.
        first.fec("again after an abort", Fec.pactor1(100, 2));

        first.driver.call("N0ZZZ", false);
        Thread.sleep(4_000);
        check("calling shows as ARQ", first.driver.linkState().mode() == LinkState.Mode.ARQ);
        first.driver.cancelCall();
        check("cancelled", first.await(5, () -> first.mode() != LinkState.Mode.ARQ) && heard("call failed") == 0);
        first.driver.call("N0ZZZ", true);
        Thread.sleep(3_000);
        check("a long path call shows as ARQ", first.driver.linkState().mode() == LinkState.Mode.ARQ);
        check("abort during a call", first.driver.abort(AbortWhat.LINK, NO_PROGRESS));
        first.driver.call("N0ZZZ", false);
        check("no answer is reported (up to " + type.noAnswerSeconds() + " s)",
                first.await(type.noAnswerSeconds() + 30, () -> heard("call failed") == 1));
        check("by then the modem has stopped", first.mode() == LinkState.Mode.LISTEN);
        check("no link was reported", heard("link up") == 0 && heard("link down") == 0);

        // Closing has to end it before it leaves Hostmode. If it doesn't, the next connect fails.
        first.driver.call("N0ZZZ", false);
        Thread.sleep(1_500);
        check("calling again, and disconnecting in the middle", first.driver.linkState().mode() == LinkState.Mode.ARQ);
    }

    private void crash() throws Exception {
        // With levels of the user's, and an end without a goodbye: the next connect shows whether they took.
        options.set(pskLevel, OWN_LEVEL);
        options.set(fskLevel, OWN_LEVEL + 1);
        Session crashed = new Session("2 levels, then a crash");
        crashed.crash();
        options.set(pskLevel, null);
        options.set(fskLevel, null);
        try (Session after = new Session("3 after the crash")) {
            Map<String, String> left = after.settings();
            check("#PSKAMPL took effect in Hostmode: " + left.get("PSKAMPL"),
                    number(left.get("PSKAMPL")).equals("" + OWN_LEVEL));
            check("#FSKAMPL took effect in Hostmode: " + left.get("FSKAMPL"),
                    number(left.get("FSKAMPL")).equals("" + (OWN_LEVEL + 1)));
            check("the init file's CWSPEED took effect: " + left.get("CWSPEED"),
                    number(left.get("CWSPEED")).equals("" + INIT_SPEED));
            check("#CMSG took effect in Hostmode: " + left.get("CMSG"), number(left.get("CMSG")).equals("0"));
            check("the callsign set with I is MYCALL: " + left.get("MYCALL"), left.get("MYCALL").contains(">N0AAA<"));
        }
    }

    /** The modem's own settings survive a crash and then two connects that fail halfway, and a lock that was typed. */
    private void cutShort(Map<String, String> before) throws Exception {
        options.set(pskLevel, OWN_LEVEL);
        options.set(fskLevel, OWN_LEVEL + 1);
        new Session("4 another crash").crash();
        options.set(pskLevel, null);
        options.set(fskLevel, null);
        new Session("5 cut off while that is put back", "PSKAMPL " + number(before.get("PSKAMPL")) + "\r");
        new Session("6 cut off in Hostmode", "I N0AAA");
        try (Session locked = new Session("7 a lock that was only typed")) {
            locked.driver.sendTyped(List.of("#LOCK 1"));
            Thread.sleep(500);
            locked.watchFor = "LOCK 0\r";
            locked.driver.close(false);
            check("the modem was locked, and disconnecting opened it", locked.seen);
        }
    }

    private static String number(String shown) {
        return shown.replaceFirst("(?s)^[^|]*:\\s*(-?\\d+).*", "$1");
    }

    private void check(String what, boolean ok) {
        check(what, ok, false);
    }

    private void check(String what, boolean ok, boolean quiet) {
        if (!ok) {
            failed++;
        }
        if (!ok || !quiet) {
            say((ok ? "ok    " : "FAIL  ") + what);
        }
    }

    private void say(String line) {
        System.out.println(line);
        if (log != null) {
            log.info("CHECK " + line);
        }
    }

    private long heard(String event) {
        synchronized (events) {
            return events.stream().filter(e -> e.startsWith(event)).count();
        }
    }

    /** One connection. */
    private final class Session implements AutoCloseable {

        private final ModemDriver driver;
        private volatile ByteLink link;
        /** Null, or what to look for in what is sent. */
        private volatile String watchFor;
        private volatile boolean seen;
        private final String callsign;

        private Session(String title) throws Exception {
            this(title, null);
        }

        /** @param cutAt null, or what is sent last: then the port closes, and the connect has to fail */
        private Session(String title, String cutAt) throws Exception {
            watchFor = cutAt;
            say("== " + title);
            log = new DebugLog(out.resolve(title.split(" ")[0]));
            log.setEnabled(true);
            driver = type.driver(new DriverContext(log, out, () -> {
                link = new RigLink(name -> simulated != null ? simulated : new SerialPortService(), capture);
                link.addByteListener((transmit, data, offset, length) -> {
                    String text = watchFor;
                    if (transmit && text != null
                            && new String(data, offset, length, StandardCharsets.ISO_8859_1).contains(text)) {
                        seen = true;
                        if (cutAt != null) {
                            link.close();
                        }
                    }
                });
                return link;
            }, null, note -> {
            }));
            started = System.nanoTime();
            OpenResult result = driver.open(OwnCalls.onlyPactor("N0AAA"), options, PROMPTS, new Events());
            callsign = result.callsign();
            if (cutAt != null) {
                check("cut off after \"" + cutAt.strip() + "\": " + result.message().replace("\n", " "),
                        seen && !result.connected());
                check("what to put back is still known", Files.exists(files.resolve("settings-backup-restore")));
                log.close();
                return;
            }
            check("connected as " + result.callsign() + ", " + result.model() + " " + result.message().replace("\n", " ")
                    + ", in " + (System.nanoTime() - started) / 1_000_000 + " ms", result.connected());
            if (!result.connected()) {
                throw new IOException("Not connected, so the rest can't be tried.");
            }
        }

        /** What the modem showed at its prompt, from the debug log. */
        private Map<String, String> settings() throws IOException {
            Map<String, String> found = new TreeMap<>();
            for (String line : Files.readString(log.logFile(), StandardCharsets.UTF_8).lines().toList()) {
                String[] part = line.replaceFirst("^.*?\\[INFO] ", "").split(": ", 2);
                if (part.length == 2 && part[0].matches("[A-Z]+( #)?")) {
                    found.putIfAbsent(part[0], part[1]);
                }
            }
            return found;
        }

        private void fec(String title, Fec how) throws Exception {
            long ends = heard("fec ended");
            long from = System.nanoTime();
            driver.sendFec("THE QUICK BROWN FOX DE N0AAA", how);
            boolean over = await(120, () -> heard("fec ended") == ends + 1);
            check("FEC " + title + ": " + (System.nanoTime() - from) / 1_000_000 + " ms", over);
        }

        private LinkState.Mode mode() {
            try {
                return driver.linkState().mode();
            } catch (IOException | InterruptedException e) {
                return null;
            }
        }

        private boolean await(int seconds, BooleanSupplier done) throws InterruptedException {
            long end = System.nanoTime() + seconds * 1_000_000_000L;
            while (!done.getAsBoolean()) {
                if (System.nanoTime() > end) {
                    return false;
                }
                Thread.sleep(50);
            }
            return true;
        }

        /** As if the program had ended without closing. */
        private void crash() throws InterruptedException {
            link.close();
            await(5, () -> heard("lost") > 0);
            log.close();
        }

        @Override
        public void close() {
            long from = System.nanoTime();
            driver.close(false);
            say("  closed in " + (System.nanoTime() - from) / 1_000_000 + " ms");
            log.close();
        }
    }

    private final class Events implements ModemListener {

        private void add(String event) {
            synchronized (events) {
                events.add(event);
            }
            say(String.format("      %7.2f s  %s", (System.nanoTime() - started) / 1e9, event));
        }

        @Override
        public void textReceived(String text) {
            add("text " + text.replace("\r", "\\r"));
        }

        @Override
        public void connectFrameHeard(String call, String line) {
            add("heard a call to " + call);
        }

        @Override
        public void linkUp(String peer, boolean longPath) {
            add("link up " + peer);
        }

        @Override
        public void linkDown(String detail) {
            add("link down: " + detail);
        }

        @Override
        public void callFailed(String detail) {
            add("call failed: " + detail);
        }

        @Override
        public void fecEnded() {
            add("fec ended");
        }

        @Override
        public void fecChanged() {
            add("fec changed");
        }

        @Override
        public void stateChanged(LinkState news) {
            log.info("CHECK state " + news);
        }

        @Override
        public void connectionLost(String message) {
            add("lost: " + message);
        }
    }

    private static final ModemDriver.AbortProgress NO_PROGRESS = new ModemDriver.AbortProgress() {
        @Override
        public void attempted() {
        }

        @Override
        public void retrying() {
        }
    };

    /** Says no to anything that needs the user. */
    private static final List<String> WARNINGS = new ArrayList<>();
    private static final ModemPrompts PROMPTS = new ModemPrompts() {
        @Override
        public void tell(String title, String message) {
            System.out.println("  " + title + ": " + message);
        }

        @Override
        public void warn(String title, String message) {
            WARNINGS.add(message);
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
}
