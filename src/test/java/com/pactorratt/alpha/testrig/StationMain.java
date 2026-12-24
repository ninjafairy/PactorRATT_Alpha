package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.BuildInfo;
import com.pactorratt.alpha.app.PactorRattAlphaApp;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialPortService;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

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
    static final String SIM_PREFIX = "SIM";
    /** A simulated TNC that acts like newer firmware, back in Listen after FEC. */
    static final String SIM_NEW_FIRMWARE = "SIM-NEW";

    /** One whose firmware uses the PD repeat count. */
    static final String SIM_PATCHED = "SIM-PATCHED";

    /** A simulated PTC-II. */
    static final String SIM_PTC2 = "SIM-PTC2";
    /** A simulated PTC-IIe. */
    static final String SIM_PTC2E = "SIM-PTC2E";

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
                controller::set);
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
            if (port.startsWith(SIM_PTC2)) {
                SimPtc2 modem = new SimPtc2(air).atRealSpeed();
                if (port.startsWith(SIM_PTC2E)) {
                    modem.model("C");
                    // As the real one that was recorded has them.
                    modem.set("LISTEN", "0");
                    modem.set("CMSG", "0");
                }
                return modem;
            }
            SimTnc tnc = new SimTnc(air, port.startsWith(SIM_NEW_FIRMWARE));
            return port.startsWith(SIM_PATCHED) ? tnc.patched() : tnc;
        } catch (IOException e) {
            throw new IllegalStateException("No simulated air", e);
        }
    }
}
