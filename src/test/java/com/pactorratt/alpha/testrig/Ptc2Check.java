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
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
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

    private final Path out;
    private final String port;
    private final CaptureLog capture;
    private final Ptc2Modem type = new Ptc2Modem();
    private final OptionValues options = new OptionValues();
    private final List<String> events = new ArrayList<>();
    private final ByteLink simulated;
    private int failed;
    private long started;
    private DebugLog log;

    private Ptc2Check(String port, Path out) throws IOException {
        this.port = port;
        this.out = out;
        capture = new CaptureLog(out.resolve(StationMain.CAPTURE));
        simulated = port.startsWith(StationMain.SIM_PREFIX) ? new SimPtc2(SimAir.pair()[0]) : null;
        options.set(Ptc2Modem.PORT.port, port);
    }

    /** @param args the port, the output folder, and perhaps {@code --no-radio} */
    public static void main(String[] args) throws Exception {
        boolean mayTransmit = args.length == 3 && args[2].equals("--no-radio");
        if (!mayTransmit) {
            System.out.println("Nothing that transmits is tried. For that, disconnect the radio and add -NoRadio.");
        }
        Ptc2Check check = new Ptc2Check(args[0], Path.of(args[1]).toAbsolutePath());
        check.run(mayTransmit);
        System.out.println(check.failed == 0 ? "All passed. Details in " + check.out
                : check.failed + " FAILED. Details in " + check.out);
        System.exit(check.failed == 0 ? 0 : 1);
    }

    private void run(boolean mayTransmit) throws Exception {
        Map<String, String> before;
        try (Session first = new Session("1 connect")) {
            before = first.settings();
            check("the levels in the settings window are the modem's own",
                    ("" + type.modemsOwn(Ptc2Modem.PSK_LEVEL)).equals(number(before.get("PSKAMPL")))
                            && ("" + type.modemsOwn(Ptc2Modem.FSK_LEVEL)).equals(number(before.get("FSKAMPL"))));
            check("standby with Listen off", first.driver.linkState().mode() == LinkState.Mode.STANDBY);
            first.driver.setListen(true);
            check("Listen", first.driver.linkState().mode() == LinkState.Mode.LISTEN);
            if (mayTransmit) {
                transmit(first);
            }
        }
        crash();
        try (Session last = new Session("4 everything is back")) {
            Map<String, String> now = last.settings();
            before.forEach((name, value) -> check(name + ": " + value + " before, " + now.get(name) + " now",
                    value.equals(now.get(name)), true));
        }
        check("nothing left to put back", !Files.exists(out.resolve("ptc2-restore.txt")));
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
        options.set(Ptc2Modem.PSK_LEVEL, OWN_LEVEL);
        options.set(Ptc2Modem.FSK_LEVEL, OWN_LEVEL + 1);
        Session crashed = new Session("2 levels, then a crash");
        crashed.crash();
        options.set(Ptc2Modem.PSK_LEVEL, null);
        options.set(Ptc2Modem.FSK_LEVEL, null);
        try (Session after = new Session("3 after the crash")) {
            Map<String, String> left = after.settings();
            check("#PSKAMPL took effect in Hostmode: " + left.get("PSKAMPL"),
                    number(left.get("PSKAMPL")).equals("" + OWN_LEVEL));
            check("#FSKAMPL took effect in Hostmode: " + left.get("FSKAMPL"),
                    number(left.get("FSKAMPL")).equals("" + (OWN_LEVEL + 1)));
            check("#CMSG took effect in Hostmode: " + left.get("CMSG"), number(left.get("CMSG")).equals("0"));
            check("the callsign set with I is MYCALL: " + left.get("MYCALL"), left.get("MYCALL").contains(">N0AAA<"));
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

        private Session(String title) throws Exception {
            say("== " + title);
            log = new DebugLog(out.resolve(title.substring(0, 1)));
            log.setEnabled(true);
            driver = type.driver(new DriverContext(log, out, () -> {
                link = new RigLink(name -> simulated != null ? simulated : new SerialPortService(), capture);
                return link;
            }, null, note -> {
            }));
            started = System.nanoTime();
            OpenResult result = driver.open("N0AAA", options, PROMPTS, new Events());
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
    private static final ModemPrompts PROMPTS = new ModemPrompts() {
        @Override
        public void tell(String title, String message) {
            System.out.println("  " + title + ": " + message);
        }

        @Override
        public void warn(String title, String message) {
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
