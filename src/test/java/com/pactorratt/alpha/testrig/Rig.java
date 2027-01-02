package com.pactorratt.alpha.testrig;

import com.google.gson.JsonObject;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.MacroFile;
import com.pactorratt.alpha.modem.pk232.PdBugResults;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.serial.SerialPortService;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The two stations, and the moves every scenario is built from. */
final class Rig {

    static final String MACRO = "rig-macro";
    private static final String NO_SUCH_PORT = "COM254";

    /** A modem the rig can test: any that the program has. */
    static final class Kind {

        static final Kind PK232 = new Kind(new Pk232Modem(), "<C>", "XO Y");
        private static final Kind PK900 = new Kind(new Pk900Modem(), "<C>", "XO Y");

        final ModemType type;
        final String id;
        /** What marks a call it hears in the transcript. Null for one that doesn't report them. */
        final String connectFrame;
        /** Null for one that takes no commands. */
        final String macroCommand;

        private Kind(ModemType type, String connectFrame, String macroCommand) {
            this.type = type;
            this.id = type.id();
            this.connectFrame = connectFrame;
            this.macroCommand = macroCommand;
        }

        static Kind of(String id) {
            if (id.equals(PK232.id)) {
                return PK232;
            }
            if (id.equals(PK900.id)) {
                return PK900;
            }
            List<ModemType> all = ModemDrivers.builtIn(() -> null).types();
            ModemType type = all.stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow(() ->
                    new IllegalArgumentException("No modem named " + id + ". There are "
                            + all.stream().map(ModemType::id).collect(Collectors.joining(", "))));
            // It only asks for the version, because the rig doesn't put back what a macro changes.
            return new Kind(type, null, type.macroHelp().isEmpty() ? null : "%V");
        }

        /** The same Host Mode and nearly the same windows. */
        boolean isAea() {
            return this == PK232 || this == PK900;
        }

        boolean canSend(Fec how) {
            return type.fec().allows(how);
        }
    }


    /**
     * How station A is set up for a scenario. B always has the plain setup.
     *
     * @param initLines  Host commands in a PK-232's {@code init.ini}
     * @param xmitEnable the XMIT enable on launch setting
     * @param badPort    A's COM port doesn't exist, so it stays disconnected
     */
    record Setup(String initLines, boolean xmitEnable, boolean badPort) {
        static final Setup PLAIN = new Setup("", false, false);
    }

    final Station a;
    final Station b;
    private final String portA;
    private final String portB;
    final Kind modemA;
    final Kind modemB;
    /** For both, or 0 for the usual speed of each. */
    private final int baud;
    final boolean real;
    /** Gets the stations' on-air reports, or null when they have them off. */
    final ReportCatcher reports;
    private int dials;
    private Setup current;
    /** Those that have been asked about their untested modem since they were started. */
    private final Set<Station> agreed = new HashSet<>();
    /** What real PK modems had before this run. */
    private final Map<Station, PkCallsigns> ownCallsigns = new HashMap<>();

    Rig(Station a, Station b, String portA, String portB, Kind modemA, Kind modemB, int baud, boolean real,
        ReportCatcher reports) {
        this.reports = reports;
        this.modemA = modemA;
        this.modemB = modemB;
        this.a = a;
        this.b = b;
        this.portA = portA;
        this.portB = portB;
        this.baud = baud;
        this.real = real;
    }

    /** Another one each time, so that tuning to it is always a change. */
    String nextDial() {
        return "14" + String.format("%03d", 200 + ++dials % 100);
    }

    /** A time limit: short for the simulated TNCs, long enough for Pactor at 100 baud for real ones. */
    int secs(int simulated, int hardware) {
        return real ? hardware : simulated;
    }

    // ---- between scenarios

    /** Both stations running, connected and idle, with nothing open but the main window. */
    void ready(Setup setup) throws IOException {
        if (!setup.equals(current) && a.running() && !a.exit()) {
            throw new Station.Failed("A had to be stopped by force");
        }
        start(a, portA, setup);
        current = setup;
        start(b, portB, Setup.PLAIN);
        for (Station s : List.of(a, b)) {
            if (s == a && setup.badPort()) {
                continue;
            }
            connect(s);
            closeFinishedLinks(s);
            closeTools(s);
            listen(s, false);
            settle(s);
        }
    }

    private void start(Station s, String port, Setup setup) throws IOException {
        if (s.running()) {
            return;
        }
        writeSettings(s, port, setup);
        agreed.remove(s);
        s.start();
    }

    /** After a failure: get both TNCs off the air and start over. */
    void recover() {
        current = null;
        for (Station s : List.of(a, b)) {
            s.exit();
        }
    }

    /** In mV peak to peak, to find the lowest level that works. Without it, a PTC sends with its own. */
    private static final String PTC_LEVEL = System.getenv("PTC_LEVEL");

    private void writeSettings(Station s, String port, Setup setup) throws IOException {
        ConfigStore store = new ConfigStore(s.folder, ModemDrivers.builtIn(() -> null));
        AppConfig config = new AppConfig();
        config.setCallsign(s.call);
        config.setPactorCallsign(s.call);
        Kind kind = s == a ? modemA : modemB;
        config.setModem(kind.id);
        OptionValues modem = config.modemOptions(kind.id);
        reachedOn(setup.badPort() ? NO_SUCH_PORT : port, kind, modem);
        if (kind.isAea()) {
            set(kind.type, modem, Pk232Modem.XMIT_ENABLE_ON_LAUNCH.key(), setup.xmitEnable());
        }
        if (PTC_LEVEL != null && kind.id.matches("ptc.*|dragon")) {
            set(kind.type, modem, "fskLevel", Integer.valueOf(PTC_LEVEL));
        }
        config.setCommitMode(CommitMode.LINE);
        config.setListenOnStart(false);
        config.setAutoConnectTnc(false);
        config.setDebugLogEnabled(true);
        config.setSendAllOnCho(true);
        config.setSuppressConnectFrames(false);
        config.setCannedHandoverText("KKK");
        config.setCannedDisconnectText("SK");
        config.setCannedCqText("CQ CQ de " + s.call);
        config.setCannedCqFooter("K");
        config.setCqRepeat(2);
        // Never a real logging program: a test contact must not reach a real log.
        config.setLoggingProgram(LoggingProgram.NONE);
        config.setFrequency(new Frequency(new BigDecimal("14088")));
        config.setOnAirReports(reports != null);
        // Nobody's: the south pole.
        config.setGridSquare("AA00aa");
        int x = s == a ? 20 : 720;
        config.setWindowMain(x + ",20,460,560");
        config.setWindowArq((x + 60) + ",200,640,520");
        config.setWindowFec((x + 60) + ",120,715,520");
        store.save(config);

        // Without what a scenario that failed may have left in it.
        Path init = store.configDir().resolve("modems").resolve(kind.type.folder()).resolve("init.ini");
        Files.deleteIfExists(init);
        kind.type.prepareFiles(store.configDir());
        if (kind.isAea()) {
            // Its last part is for these.
            Files.writeString(init, setup.initLines().replace("\n", "\r\n"),
                    StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        } else if ((s == a ? modemB : modemA).isAea() && kind.id.matches("ptc.*|dragon")) {
            // A PK-232 is fixed on 2110 and 2310 Hz. TONES 4, which the driver sets, is 710 Hz lower. On the air the dial
            // makes up for that, but a cable has none. TONES 1 is 2100 and 2300 Hz.
            Files.writeString(init, "TONES = 1\r\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        }
        knownFirmware(store.configDir());
        MacroFile macros = new MacroFile(store.configDir(), "");
        Files.deleteIfExists(macros.file());
        macros.ensureFile();
        List<String> lines = new ArrayList<>(List.of("typed by macro", ">sent by macro", ">>literal arrow"));
        if (kind.macroCommand != null) {
            lines.add("\\" + kind.macroCommand);
        }
        macros.add(MACRO, lines);
    }

    private void reachedOn(String port, Kind kind, OptionValues modem) {
        set(kind.type, modem, "comPort", port);
        if (baud != 0) {
            set(kind.type, modem, "baudRate", baud);
        }
    }

    /** Safe, because each of these options has the type its value is given with here. */
    @SuppressWarnings("unchecked")
    private static void set(ModemType type, OptionValues values, String key, Object value) {
        ModemOption<?> option = type.options().stream().filter(o -> o.key().equals(key)).findFirst().orElseThrow();
        values.set((ModemOption<Object>) option, value);
    }

    /** As if every TNC had been checked for the PD bug and has it, so connecting is the same for each. */
    static void knownFirmware(Path configDir) throws IOException {
        PdBugResults results = new PdBugResults(configDir);
        for (String firmware : List.of("93 03 05 C2", "93 12 01 C2", "95 09 13 C2", "98 08 10 C2")) {
            results.save(firmware, PdBugResults.Result.BUG);
        }
        new com.pactorratt.alpha.modem.pk900.PdBugResults(configDir).save("95 09 15 E3",
                com.pactorratt.alpha.modem.pk900.PdBugResults.Result.BUG);
    }

    // ---- moves

    /** Connects as with a TNC this station has never seen, through the PD bug check, and shows what FEC can do. */
    void connectForTheFirstTime(Station s) throws IOException {
        disconnect(s);
        Files.delete(ConfigStore.configDir(s.folder).resolve(PdBugResults.FILE_NAME));
        pressConnect(s);
        s.waitFor("the message about the check", 60, state -> state.dialogs().contains("New modem firmware"));
        s.press("dialog:New modem firmware", "OK");
        s.waitFor("TNC connection", 90, Station.State::connected);
        s.waitFor("the result closed by itself", 20, state -> state.dialogs().isEmpty());
        s.expect("transmitting allowed again", state -> !state.flag("xmitInhibited"));
        listen(s, true);
    }

    /** Presses Connect. The first time, a modem nobody has tried on a real one yet needs the user's OK. */
    void pressConnect(Station s) {
        s.menu("Modem", "Connect");
        if (!(s == a ? modemA : modemB).type.tested() && agreed.add(s)) {
            s.waitFor("the question about an untested modem", 20, state -> state.dialogs().contains("Untested modem"));
            s.press("dialog:Untested modem", "Yes");
        }
    }

    void connect(Station s) {
        if (!s.state().connected()) {
            pressConnect(s);
            s.waitFor("TNC connection", 60, Station.State::connected);
        }
        Kind kind = s == a ? modemA : modemB;
        if (real && kind.isAea() && !ownCallsigns.containsKey(s)) {
            try {
                ownCallsigns.put(s, PkCallsigns.before(kind.type, ConfigStore.configDir(s.folder)));
            } catch (IOException e) {
                throw new Station.Failed("the callsigns that " + s.name + "'s TNC had can't be read: " + e.getMessage());
            }
        }
    }

    /**
     * Gives real PK modems the callsigns they had before the run. Only once both stations have ended.
     *
     * @return what went wrong
     */
    List<String> putCallsignsBack() throws InterruptedException {
        List<String> problems = new ArrayList<>();
        for (Map.Entry<Station, PkCallsigns> one : ownCallsigns.entrySet()) {
            Station s = one.getKey();
            OptionValues modem = new OptionValues();
            reachedOn(s == a ? portA : portB, s == a ? modemA : modemB, modem);
            try {
                one.getValue().putBack(modem, SerialPortService::new, new PtcDelays.Said());
                System.out.println("      " + s.name + "'s TNC has its own callsigns again: " + one.getValue().own());
            } catch (IOException e) {
                problems.add(s.name + "'s TNC still has the callsign " + s.call + " instead of its own, " + one.getValue().own()
                        + ". Connect it in PactorRATT with your own callsign. " + e.getMessage());
            }
        }
        return problems;
    }

    void disconnect(Station s) {
        s.menu("Modem", "Disconnect");
        s.waitFor("TNC disconnect", 20, state -> !state.flag("connected") && !state.flag("busy"));
        settle(s);
    }

    void listen(Station s, boolean on) {
        boolean now = s.state().window("fec") != null;
        if (on && !now) {
            s.press("main", "Monitor (FEC)");
            s.waitFor("FEC window", 20, state -> state.window("fec") != null);
            // The SCS modems say so. A PK-232 says that it is phasing, and a DXP38 nothing.
            if ((s == a ? modemA : modemB).id.matches("ptc.*|dragon")) {
                s.waitFor("LISTENING on the chip", 20, state -> state.field("fec", "linkStatus").equals("LISTENING"));
            }
        } else if (!on && now) {
            s.close("fec");
            s.waitFor("FEC window closed", 20, state -> state.window("fec") == null);
        }
        settle(s);
    }

    void startCall(Station from, String call) {
        from.type("main", "callsign", call);
        from.press("main", "Call (ARQ)");
    }

    /** Calls and waits until both sides show the link and know who is sending. */
    void link(Station from, Station to) {
        startCall(from, to.call);
        from.waitFor("link", secs(10, 90), Station.State::linked);
        to.waitFor("link", secs(10, 90), Station.State::linked);
        from.waitFor("ISS after calling", secs(10, 60), Station.State::iss);
        to.waitFor("IRS after being called", secs(10, 60), Station.State::irs);
        settle(from);
        settle(to);
    }

    /** Types it and sends it. */
    void send(Station s, String window, String text) {
        s.type(window, "compose", text);
        s.press(window, window.equals("fec") ? "Send FEC" : "Send");
    }

    void waitForText(Station s, String window, String text) {
        s.waitFor("\"" + text + "\" in the transcript", secs(20, 300),
                state -> state.field(window, "transcript").contains(text));
    }

    void waitForTurn(Station iss, Station irs) {
        iss.waitFor("ISS", secs(10, 120), Station.State::iss);
        irs.waitFor("IRS", secs(10, 120), Station.State::irs);
        settle(iss);
        settle(irs);
    }

    void waitForLinkEnd() {
        a.waitFor("end of the link", secs(20, 300), state -> !state.linked());
        b.waitFor("end of the link", secs(20, 300), state -> !state.linked());
        settle(a);
        settle(b);
    }

    void hangUp(Station iss) {
        iss.press("arq", "Disconnect now");
        waitForLinkEnd();
    }

    /** Abort takes two presses. */
    void abort(Station s, String window) {
        s.press(window, "Abort");
        s.press(window, "Press|Again");
        s.waitFor("[Abort successful]", secs(20, 60),
                state -> state.field(window, "transcript").contains("[Abort successful]"));
    }

    void settle(Station s) {
        s.settle(secs(1000, 2500));
    }

    void closeFinishedLinks(Station s) {
        for (int i = 0; i < 10; i++) {
            List<JsonObject> open = s.state().windows("arq");
            if (open.isEmpty()) {
                return;
            }
            int before = open.size();
            s.close("arq");
            s.waitFor("ARQ window closed", 10, state -> state.windows("arq").size() < before);
        }
    }

    private void closeTools(Station s) {
        for (JsonObject tool : s.state().windows("other")) {
            s.close("other:" + tool.get("title").getAsString());
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new Station.Failed(what);
        }
    }

    /** A scenario's steps, which may fail with {@link Station.Failed}. */
    @FunctionalInterface
    interface Steps {
        void run(Rig rig) throws IOException;
    }
}
