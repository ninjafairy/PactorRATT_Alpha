package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.BuildInfo;
import com.pactorratt.alpha.app.PactorRattAlphaApp;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.onair.ReportServer;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialPortService;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Starts the program as one test station: the normal program, plus a capture log and a control port
 * on this PC. Refuses to start in a folder without {@link #MARKER}, so a test jar copied somewhere
 * else can't key a real radio from a script.
 */
public final class StationMain {

    /** The runner writes this file once it has been told the TNCs are joined by a cable. */
    static final String MARKER = "cable-test-station.txt";
    static final String CAPTURE = "capture.log";
    static final String CONTROL_PORT = "ptr.testrig.control";
    static final String AIR_PORT = "ptr.testrig.air";
    /** Where its on-air reports go, when they are on. Nobody is there without it. */
    static final String REPORTS = "ptr.testrig.reports";
    private static final String NOWHERE = "http://127.0.0.1:9/";
    static final String SIM_PREFIX = "SIM";
    /** A simulated TNC that acts like newer firmware, back in Listen after FEC. */
    static final String SIM_NEW_FIRMWARE = "SIM-NEW";

    /** One whose firmware uses the PD repeat count. */
    static final String SIM_PATCHED = "SIM-PATCHED";

    /** Each simulated modem but the PK-232's, by the ID of its type. */
    private static final Map<String, Function<SimAir, ByteLink>> SIMULATED = Map.of(
            "ptc2", air -> new SimPtc2(air).atRealSpeed(),
            "ptc2e", air -> {
                SimPtc2 modem = new SimPtc2(air).atRealSpeed().model("C");
                // As the real one that was recorded has them.
                modem.set("LISTEN", "0");
                modem.set("CMSG", "0");
                return modem;
            },
            "ptc2ex", air -> new SimPtc2(air).atRealSpeed().model("D"),
            "ptc2pro", air -> new SimPtc2(air).atRealSpeed().model("B"),
            "ptc2usb", air -> new SimPtc2(air).atRealSpeed().model("E"),
            "ptc3usb", air -> new SimPtc2(air).atRealSpeed().model("L").licensed(),
            "dragon", SimDragon::new,
            "pk900", air -> new SimTnc(air, false, SimTnc.PK900_V7_1),
            "dxp38", SimDxp38::new);

    /** The port name of a simulated modem. @param type its ID */
    static String simulated(String type) {
        return SIM_PREFIX + "-" + type.toUpperCase(Locale.ROOT);
    }

    static final int EXIT_NOT_A_STATION = 2;

    private StationMain() {
    }

    public static void main(String[] args) throws IOException, URISyntaxException {
        Path folder = Path.of(StationMain.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toAbsolutePath().getParent();
        String refusal = refusal(folder, BuildInfo.experimentalId().orElse(null),
                Integer.getInteger(CONTROL_PORT));
        if (refusal != null) {
            System.err.println(refusal);
            System.exit(EXIT_NOT_A_STATION);
        }
        CaptureLog capture = new CaptureLog(folder.resolve(CAPTURE));
        capture.shown("station started: " + BuildInfo.displayBuild());
        AtomicReference<AppController> controller = new AtomicReference<>();
        new WindowWatcher(capture).install();
        new ControlServer(Integer.getInteger(CONTROL_PORT), new WindowDriver(controller::get, capture)).start();

        Map<String, ByteLink> simulated = new ConcurrentHashMap<>();
        PactorRattAlphaApp.run(
                ModemDrivers.builtIn(() -> new RigLink(port -> port.startsWith(SIM_PREFIX)
                        // Kept between connects, as a real TNC keeps its settings.
                        ? simulated.computeIfAbsent(port, StationMain::simulate)
                        : new SerialPortService(), capture)),
                reports(System.getProperty(REPORTS)), controller::set);
    }

    /**
     * Always marked as simulated, also with real modems: they are joined by a cable, so nothing is on the air.
     *
     * @param address null for nowhere
     */
    static ReportServer reports(String address) {
        return new ReportServer(URI.create(address == null ? NOWHERE : address), true);
    }

    /** Why this can't run as a station, or null when it can. */
    static String refusal(Path folder, String experimentalId, Integer controlPort) {
        if (experimentalId == null) {
            return "This is not a test build.";
        }
        if (!Files.isRegularFile(folder.resolve(MARKER))) {
            return "This folder is not a cable test station (no " + MARKER + "). Start it with testStations.ps1.";
        }
        if (controlPort == null) {
            return "No control port. Start it with testStations.ps1.";
        }
        return null;
    }

    private static ByteLink simulate(String port) {
        try {
            SimAir air = SimAir.connect(Integer.getInteger(AIR_PORT));
            for (Map.Entry<String, Function<SimAir, ByteLink>> modem : SIMULATED.entrySet()) {
                if (port.equals(simulated(modem.getKey()))) {
                    return modem.getValue().apply(air);
                }
            }
            SimTnc tnc = new SimTnc(air, port.startsWith(SIM_NEW_FIRMWARE));
            return port.startsWith(SIM_PATCHED) ? tnc.patched() : tnc;
        } catch (IOException e) {
            throw new IllegalStateException("No simulated air", e);
        }
    }
}
