package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk232.HostEvent;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.LinkMessageParser;
import com.pactorratt.alpha.modem.pk232.OpmodeParser;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The code against what two real PK-232s did. A was v7.0a and B v7.2 in {@code pk232-baseline}, and the
 * other way round in {@code pk232-baseline-swapped}. Both were sent the same commands.
 */
@Execution(ExecutionMode.CONCURRENT)
class BaselineTest {

    private static final Path RESOURCES = Path.of("src/test/resources");

    @TempDir
    Path folder;

    /**
     * The recordings are from before the program read the TNC's settings, when it set the same ones at every connect.
     * A new TNC still has to end up like that, whichever of them had to be set. Only compression is on now, and was off.
     */
    @Test
    void aConnectSetsWhatItDidInTheRecordings() throws Exception {
        for (String recording : List.of("pk232-baseline/connect-A.txt", "pk232-baseline-swapped/connect-A.txt")) {
            SimTnc tnc = new SimTnc(SimAir.pair()[0], false);
            // The TNCs in the recordings weren't checked for the PD bug at connect.
            Rig.knownFirmware(folder);
            ModemDriver driver = new Pk232Modem().driver(
                    new DriverContext(new DebugLog(folder), folder, () -> tnc, null, note -> {
                    }));
            assertEquals(OpenResult.connected("supported v7.1", "N0AAA"),
                    driver.open("N0AAA", new OptionValues(), new RecordingPrompts(false), new RecordingListener()));
            List<String> script = CaptureScript.of(Files.readString(RESOURCES.resolve(recording)), "N0AAA", "N0BBB");
            for (Map.Entry<String, String> set : Map.of("cmd HPN", "HP=N", "cmd EAN", "EA=N", "cmd PBY", "PB=Y",
                    "cmd PH0", "PH=1", "cmd WON", "WO=N", "cmd ML{A}", "ML=N0AAA", "cmd Mf{A}", "Mf=N0AAA", "cmd AA80", "AA=80",
                    "cmd UB10 ON", "UB10=Y").entrySet()) {
                assertTrue(script.contains(set.getKey()), recording + " has no " + set.getKey());
                String[] part = set.getValue().split("=");
                assertEquals(part[1], tnc.settings.get(part[0]), set.getKey());
            }
            driver.close(false);
        }
    }

    @Test
    void everyFrameTheTncsSentIsUnderstood() throws IOException {
        int frames = 0;
        for (Map.Entry<String, String> recording : recordings().entrySet()) {
            String name = recording.getKey();
            int linkUps = 0;
            for (HostFrameCodec.Frame frame : received(recording.getValue())) {
                frames++;
                HostEvent.Type type = HostFrameCodec.classifyCtl(frame.ctl);
                assertTrue(type != HostEvent.Type.UNKNOWN_FRAME, () -> name + ": CTL " + frame.ctl);
                if (OpmodeParser.isOpmodeFrame(frame)) {
                    OpmodeParser.Decoded state = OpmodeParser.decode(frame);
                    assertNotNull(state, () -> name + ": " + text(frame));
                    assertTrue(state.modeName.startsWith("Pactor "), () -> name + ": " + text(frame));
                    assertNotNull(state.pactorBaud, () -> name + ": " + text(frame));
                    assertNotNull(state.transmit, () -> name + ": " + text(frame));
                } else if (type == HostEvent.Type.LINK_MESSAGE) {
                    assertTrue(LinkMessageParser.isUbit10StatusChange(frame) || LinkMessageParser.isTimeout(frame)
                                    || LinkMessageParser.connectedPeer(frame) != null
                                    || LinkMessageParser.disconnectedPeer(frame) != null,
                            () -> name + ": " + text(frame));
                    linkUps += LinkMessageParser.connectedPeer(frame) == null ? 0 : 1;
                }
            }
            long windows = recording.getValue().lines().filter(l -> l.contains(" UI opened: PtR ARQ")).count();
            assertEquals(windows, linkUps, name + ": one ARQ window for each link");
        }
        assertTrue(frames > 1000, "only " + frames + " frames");
    }

    private static Map<String, String> recordings() throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> files = Files.walk(RESOURCES)) {
            for (Path file : files.filter(f -> f.toString().matches(".*pk232-baseline.*-[AB]\\.txt")).toList()) {
                out.put(RESOURCES.relativize(file).toString(), Files.readString(file));
            }
        }
        return out;
    }

    /** Text the TNC sends before Host Mode isn't framed, and is skipped. */
    private static List<HostFrameCodec.Frame> received(String capture) {
        HostFrameCodec.FrameParser parser = new HostFrameCodec.FrameParser();
        List<HostFrameCodec.Frame> out = new ArrayList<>();
        for (String line : capture.split("\n")) {
            String[] part = line.strip().split(" ", 3);
            if (part.length == 3 && part[1].equals(CaptureLog.RX)) {
                byte[] bytes = HexFormat.ofDelimiter(" ").parseHex(part[2]);
                out.addAll(parser.feed(bytes, 0, bytes.length));
            }
        }
        return out;
    }

    private static String text(HostFrameCodec.Frame frame) {
        return new String(frame.payload, StandardCharsets.ISO_8859_1);
    }
}
