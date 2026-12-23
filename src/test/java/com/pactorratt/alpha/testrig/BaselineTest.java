package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.HostCommandIni;
import com.pactorratt.alpha.hostmode.CallsignLineParser;
import com.pactorratt.alpha.hostmode.HostEvent;
import com.pactorratt.alpha.hostmode.HostFrameCodec;
import com.pactorratt.alpha.hostmode.LinkMessageParser;
import com.pactorratt.alpha.hostmode.OpmodeParser;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.pk232.Pk232ModemDriver;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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
    private static final String CONNECT = "menu: TNC > Connect";

    @TempDir
    Path folder;

    @Test
    void connectOnV70aSendsWhatItDidInTheRecording() throws Exception {
        connect("pk232-baseline/connect-A.txt", "supported v7.0a", "", false);
    }

    @Test
    void connectOnV72SendsWhatItDidInTheRecording() throws Exception {
        connect("pk232-baseline-swapped/connect-A.txt", "supported v7.2", "", false);
    }

    @Test
    void connectWithInitLinesAndXmitEnable() throws Exception {
        connect("pk232-baseline/connect-init-lines-A.txt", "supported v7.0a", "HP N\r\nEA N\r\n", true);
    }

    private void connect(String recording, String firmware, String initLines, boolean xmitEnable) throws Exception {
        ReplayLink tnc = new ReplayLink(Files.readString(RESOURCES.resolve(recording)), CONNECT);
        AppConfig config = new AppConfig();
        config.setCallsign("N0AAA");
        config.setXmitEnableOnLaunch(xmitEnable);
        HostCommandIni ini = new HostCommandIni(folder);
        ini.ensureFile();
        Files.writeString(ini.file(), initLines, StandardOpenOption.APPEND);

        Pk232ModemDriver driver = new Pk232ModemDriver(
                new DriverContext(new DebugLog(folder), folder, () -> tnc, null));
        OpenResult result = driver.open(config, new RecordingPrompts(false));
        assertEquals(OpenResult.connected(firmware, "N0AAA"), result);
        // The controller asks this itself, until XMIT Inhibit moves into the driver.
        assertFalse(driver.session().sendCommand("XO", 1000).text().isEmpty());
        assertEquals(List.of(), tnc.notSent());
        driver.session().close();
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

    @Test
    void aCallToSomeoneElseIsHeardAsConnectFrames() throws IOException {
        StringBuilder heard = new StringBuilder();
        for (HostFrameCodec.Frame frame : received(
                Files.readString(RESOURCES.resolve("pk232-baseline/call-heard-B.txt")))) {
            if (HostFrameCodec.isInboundDataCtl(frame.ctl)) {
                heard.append(text(frame));
            }
        }
        List<String> tokens = heard.toString().lines().map(CallsignLineParser::connectToken)
                .filter(t -> t != null).toList();
        assertFalse(tokens.isEmpty(), heard.toString());
        assertTrue(tokens.stream().allMatch("N0ZZZ"::startsWith), tokens.toString());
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
