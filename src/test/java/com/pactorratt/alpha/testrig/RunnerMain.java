package com.pactorratt.alpha.testrig;

import com.fazecast.jSerialComm.SerialPort;
import com.pactorratt.alpha.testrig.Rig.Kind;
import com.pactorratt.alpha.testrig.Scenarios.Scenario;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Runs the scenarios on two stations and writes the captures and a report. See {@code docs/Test_Rig.md}. */
public final class RunnerMain {

    private static final Set<String> SWITCHES = Set.of("sim", "sim-new-firmware", "sim-patched", "cable", "list",
            "with-reports");
    private static final Set<String> VALUES =
            Set.of("port1", "port2", "call1", "call2", "baud", "only", "compare", "save-baseline", "out", "show",
                    "modem", "modem2", "reports");

    /** Which firmware each station had, kept with a baseline so its recordings all come from one arrangement. */
    private static final String STATIONS = "stations.txt";

    private final Map<String, String> options;
    private final StringBuilder report = new StringBuilder();

    private RunnerMain(Map<String, String> options) {
        this.options = options;
    }

    public static void main(String[] args) throws Exception {
        int exit;
        try {
            exit = new RunnerMain(parse(args)).run();
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            exit = 2;
        }
        System.exit(exit);
    }

    static Map<String, String> parse(String[] args) {
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String name = args[i].startsWith("--") ? args[i].substring(2) : "";
            if (SWITCHES.contains(name)) {
                out.put(name, "");
            } else if (VALUES.contains(name) && i + 1 < args.length) {
                out.put(name, args[++i]);
            } else {
                throw new IllegalArgumentException("Unknown or incomplete option: " + args[i]);
            }
        }
        boolean sim = out.containsKey("sim") || out.containsKey("sim-new-firmware") || out.containsKey("sim-patched");
        if (out.containsKey("list") || out.containsKey("show")) {
            return out;
        }
        if (sim == out.containsKey("port1") || out.containsKey("port1") != out.containsKey("port2")) {
            throw new IllegalArgumentException("Give either --sim, or both --port1 and --port2.");
        }
        if (!sim && !out.containsKey("cable")) {
            throw new IllegalArgumentException("Real TNCs need --cable, which says that the two are joined by an "
                    + "audio cable and no radio is connected to either one.");
        }
        if (out.containsKey("reports") && !out.get("reports").matches("https?://[^/\\s]+/\\S*")) {
            throw new IllegalArgumentException("--reports needs the whole address, such as https://example.com/checkin/pactorratt.");
        }
        if (sim && out.containsKey("save-baseline")) {
            throw new IllegalArgumentException("A baseline must come from real TNCs, not simulated ones.");
        }
        return out;
    }

    private int run() throws Exception {
        Kind modemA = Kind.of(options.getOrDefault("modem", Kind.PK232.id));
        Kind modemB = Kind.of(options.getOrDefault("modem2", modemA.id));
        List<Scenario> chosen = choose(options.get("only"), modemA, modemB);
        if (options.containsKey("list")) {
            for (Scenario s : Scenarios.all(modemA, modemB)) {
                System.out.printf("%-26s %s%n", s.name(), s.about());
            }
            System.out.println("Only when named:");
            for (Scenario s : Scenarios.extra(modemA, modemB)) {
                System.out.printf("%-26s %s%n", s.name(), s.about());
            }
            return 0;
        }
        if (options.containsKey("show")) {
            script(Path.of(options.get("show"))).forEach(System.out::println);
            return 0;
        }
        boolean real = options.containsKey("port1");
        String simPort = options.containsKey("sim-patched") ? StationMain.SIM_PATCHED
                : options.containsKey("sim-new-firmware") ? StationMain.SIM_NEW_FIRMWARE : StationMain.SIM_PREFIX;
        String port1 = options.getOrDefault("port1", simulated(modemA, simPort));
        String port2 = options.getOrDefault("port2", simulated(modemB, simPort));
        if (real) {
            requirePorts(port1, port2);
        }
        Path out = Path.of(options.getOrDefault("out", "run-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")))).toAbsolutePath();
        Files.createDirectories(out.resolve("captures"));

        boolean reporting = options.containsKey("reports") || options.containsKey("with-reports")
                || chosen.stream().anyMatch(OnAirScenarios::isOne);
        URI passOnTo = options.containsKey("reports") ? URI.create(options.get("reports")) : null;
        try (SimAir.Hub hub = real ? null : new SimAir.Hub();
             ReportCatcher reports = reporting ? new ReportCatcher(passOnTo) : null) {
            boolean tries = chosen.stream().anyMatch(TryScenarios::isOne);
            Station a = station("A", options.getOrDefault("call1", "N0AAA"), out, hub, reports, tries);
            Station b = station("B", options.getOrDefault("call2", "N0BBB"), out, hub, reports, tries);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                a.stopByForce();
                b.stopByForce();
            }));
            Rig rig = new Rig(a, b, port1, port2, modemA, modemB,
                    Integer.parseInt(options.getOrDefault("baud", "0")), real, reports);
            String modems = modemA == modemB && modemA == Kind.PK232 ? "TNCs" : modemA.id + " and " + modemB.id;
            say((real ? "Real " + modems + " on " + port1 + " and " + port2
                    : "SIMULATED " + modems + ", which prove nothing about real ones")
                    + ", " + chosen.size() + " scenarios, results in " + out);
            if (reporting) {
                say("On-air reports are on, marked as simulated, and go to this PC" + (passOnTo == null ? " only" : " and " + passOnTo));
            }
            int failed = 0;
            for (Scenario scenario : chosen) {
                if (!runOne(rig, scenario, out)) {
                    failed++;
                }
            }
            boolean cleanEnd = a.exit() & b.exit();
            if (!cleanEnd) {
                failed++;
                say("FAIL  a station had to be stopped by force at the end");
            }
            for (String problem : rig.putCallsignsBack()) {
                failed++;
                say("FAIL  " + problem);
            }
            say(failed == 0 ? "All " + chosen.size() + " passed." : failed + " failed.");
            if (reporting) {
                Files.writeString(out.resolve("on-air-reports.txt"), reports.log(), StandardCharsets.UTF_8);
                long wrong = reports.log().lines().filter(line -> line.contains("  WRONG: ")).count();
                say(reports.log().lines().count() + " on-air reports in on-air-reports.txt, " + wrong + " against the format");
                failed += (int) wrong;
            }
            Files.writeString(out.resolve("report.txt"), report, StandardCharsets.UTF_8);
            boolean saved = !options.containsKey("save-baseline") || saveBaseline(failed, chosen, out, rig);
            return failed == 0 && saved ? 0 : 1;
        }
    }

    private boolean runOne(Rig rig, Scenario scenario, Path out) throws IOException {
        long started = System.nanoTime();
        String problem = null;
        long fromA = 0;
        long fromB = 0;
        try {
            rig.ready(scenario.setup());
            fromA = rig.a.captureSize();
            fromB = rig.b.captureSize();
            scenario.steps().run(rig);
            for (Station s : List.of(rig.a, rig.b)) {
                if (s.running() && !s.state().dialogs().isEmpty()) {
                    throw new Station.Failed(s.name + " left a dialog open: " + s.state().dialogs());
                }
            }
        } catch (Station.Failed e) {
            problem = e.getMessage();
        } catch (RuntimeException e) {
            problem = "the rig itself failed: " + e;
        }
        String difference = null;
        for (Station s : List.of(rig.a, rig.b)) {
            String capture = s.captureSince(s == rig.a ? fromA : fromB);
            String file = scenario.name() + "-" + s.name + ".txt";
            Files.writeString(out.resolve("captures").resolve(file),
                    header(rig) + capture, StandardCharsets.UTF_8);
            if (problem == null && options.containsKey("compare")) {
                String d = compare(Path.of(options.get("compare")).resolve(file), capture, rig);
                difference = d == null ? difference : s.name + " " + d;
            }
        }
        if (problem == null) {
            problem = difference;
        }
        say(String.format("%-5s %-26s %5.1f s%s", problem == null ? "ok" : "FAIL", scenario.name(),
                (System.nanoTime() - started) / 1e9, problem == null ? "" : "  " + problem));
        if (problem != null && difference == null) {
            rig.recover();
        }
        return problem == null;
    }

    private static String header(Rig rig) {
        return "# calls " + rig.a.call + " " + rig.b.call + "\n";
    }

    private static String compare(Path baseline, String capture, Rig rig) throws IOException {
        if (!Files.exists(baseline)) {
            return "has no baseline: " + baseline;
        }
        List<String> recorded = script(baseline);
        List<String> now = CaptureScript.of(capture, rig.a.call, rig.b.call);
        return isOld(baseline.getParent()) ? CaptureScript.difference(CaptureScript.withoutSetUp(recorded), CaptureScript.withoutSetUp(now))
                : CaptureScript.difference(recorded, now);
    }

    /** Whether it is a PK-232's from before the program read its settings, when it set the same ones each time. */
    private static boolean isOld(Path baseline) throws IOException {
        Path connect = baseline.resolve("connect-A.txt");
        return Files.exists(connect) && Collections.indexOfSubList(script(connect), List.of("cmd HPN", "cmd EAN")) >= 0;
    }

    /** The script of a saved capture, whose first line names the two callsigns. */
    private static List<String> script(Path capture) throws IOException {
        String text = Files.readString(capture, StandardCharsets.UTF_8);
        String[] calls = text.lines().findFirst().orElse("").split(" ");
        if (calls.length != 4) {
            throw new IllegalArgumentException("Not a capture from this rig: " + capture);
        }
        return CaptureScript.of(text, calls[2], calls[3]);
    }

    /** One line per station, or for one that hasn't connected in this run, nothing. */
    private static String firmware(Rig rig) throws IOException {
        StringBuilder text = new StringBuilder();
        for (Station s : List.of(rig.a, rig.b)) {
            String firmware = CaptureScript.firmware(s.captureSince(0));
            if (!firmware.isEmpty()) {
                text.append(s.name).append(' ').append(firmware).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Why these TNCs' recordings don't belong in this baseline, or null when they do. Comparing has no
     * such limit: v7.0a and v7.2 were sent exactly the same commands.
     */
    private static String otherFirmware(Path baseline, Rig rig) throws IOException {
        Path file = baseline.resolve(STATIONS);
        if (!Files.exists(file)) {
            return null;
        }
        List<String> recorded = Files.readString(file, StandardCharsets.UTF_8).lines().toList();
        for (String station : firmware(rig).lines().toList()) {
            if (!recorded.contains(station)) {
                return "firmware " + station + " but the baseline has " + recorded + ". Are the ports swapped?";
            }
        }
        return null;
    }

    private boolean saveBaseline(int failed, List<Scenario> chosen, Path out, Rig rig) throws IOException {
        Path to = Path.of(options.get("save-baseline"));
        String problem = failed > 0 ? "something failed" : otherFirmware(to, rig);
        if (problem != null) {
            System.out.println("Baseline not saved: " + problem);
            return false;
        }
        Files.createDirectories(to);
        Files.writeString(to.resolve(STATIONS), firmware(rig), StandardCharsets.UTF_8);
        for (Scenario s : chosen) {
            for (String station : List.of("A", "B")) {
                String file = s.name() + "-" + station + ".txt";
                Files.copy(out.resolve("captures").resolve(file), to.resolve(file),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        }
        System.out.println("Baseline saved in " + to.toAbsolutePath());
        return true;
    }

    private static String simulated(Kind modem, String pk232) {
        return modem == Kind.PK232 ? pk232 : StationMain.simulated(modem.id);
    }

    private static List<Scenario> choose(String only, Kind modemA, Kind modemB) {
        if (only == null) {
            return Scenarios.all(modemA, modemB);
        }
        List<Scenario> out = new ArrayList<>();
        for (String name : only.split(",")) {
            if (name.trim().startsWith("!")) {
                out.removeIf(s -> s.name().equals(name.trim().substring(1)));
                continue;
            }
            if (name.trim().endsWith("*")) {
                String start = name.trim().replace("*", "");
                Stream.concat(Scenarios.all(modemA, modemB).stream(), Scenarios.extra(modemA, modemB).stream())
                        .filter(s -> s.name().startsWith(start)).forEach(out::add);
                continue;
            }
            out.add(Stream.concat(Scenarios.all(modemA, modemB).stream(), Scenarios.extra(modemA, modemB).stream()).filter(s -> s.name().equals(name.trim())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("No scenario named " + name)));
        }
        return out;
    }

    private static void requirePorts(String port1, String port2) {
        List<String> found = Arrays.stream(SerialPort.getCommPorts()).map(SerialPort::getSystemPortName).toList();
        if (port1.equals(port2) || !found.contains(port1) || !found.contains(port2)) {
            throw new IllegalArgumentException("Need two different COM ports. Asked for " + port1 + " and " + port2
                    + ". This PC has " + found + ".");
        }
    }

    /**
     * A folder with its own copy of the test jar, marked as a cable test station.
     *
     * @param tries its modems also take what no build lets a user change yet
     */
    private static Station station(String name, String call, Path out, SimAir.Hub hub, ReportCatcher reports, boolean tries)
            throws IOException, URISyntaxException {
        Path jar = Path.of(RunnerMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isRegularFile(jar)) {
            throw new IllegalArgumentException("Run this from the test jar. testStations.ps1 does that.");
        }
        Path folder = out.resolve(name);
        Files.createDirectories(folder);
        Path copy = folder.resolve(jar.getFileName());
        Files.copy(jar, copy, StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(folder.resolve(StationMain.MARKER),
                "This station's TNC is joined to the other one by an audio cable. No radio is connected.\r\n");
        List<String> command = new ArrayList<>();
        // The running java.exe, not the one on the PATH, which starts another process that is hard to stop.
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("--enable-native-access=ALL-UNNAMED");
        if (hub != null) {
            command.add("-D" + StationMain.AIR_PORT + "=" + hub.port());
        }
        if (reports != null) {
            command.add("-D" + StationMain.REPORTS + "=" + reports.address());
        }
        if (tries) {
            command.add("-D" + StationMain.TRIES + "=true");
        }
        command.add("-jar");
        command.add(copy.toString());
        return new Station(name, call, folder, command);
    }

    private void say(String line) {
        System.out.println(line);
        report.append(line).append(System.lineSeparator());
    }
}
