package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.hostmode.HostEvent;
import com.pactorratt.alpha.hostmode.HostFrameCodec;
import com.pactorratt.alpha.hostmode.HostSession;
import com.pactorratt.alpha.hostmode.LinkMessageParser;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The simulated pair links, talks, changes over and disconnects, so the rig has something to run on. */
class SimTncTest {

    @TempDir
    Path folder;

    private final class End {
        final HostSession session;
        final StringBuffer text = new StringBuffer();
        final StringBuffer links = new StringBuffer();

        End(SimAir air, String call) throws Exception {
            session = new HostSession(new DebugLog(folder), new SimTnc(air, false));
            session.open(new AppConfig());
            session.addListener(e -> {
                if (e.type() == HostEvent.Type.INBOUND_DATA) {
                    text.append(new String(e.frame().payload, StandardCharsets.ISO_8859_1));
                } else if (e.type() == HostEvent.Type.LINK_MESSAGE) {
                    links.append(LinkMessageParser.describe(e.frame())).append('\n');
                }
            });
            session.sendAsciiLine("HOST ON");
            assertTrue(session.probeOgg(1000));
            session.sendCommand("ML" + call, 1000);
        }

        void send(String data) throws IOException, InterruptedException {
            session.sendData(0, data.getBytes(StandardCharsets.US_ASCII), 1000);
        }
    }

    @Test
    void callTextChangeoverAndDisconnect() throws Exception {
        SimAir[] cable = SimAir.pair();
        End a = new End(cable[0], "N0AAA");
        End b = new End(cable[1], "N0BBB");
        a.session.sendCommand("PGN0BBB", 1000);
        await(() -> a.links.toString().contains("CONNECTED to N0BBB") && b.links.toString().contains("CONNECTED to N0AAA"));
        a.send("hello\r\u001A");
        await(() -> b.text.toString().equals("hello\r"));
        await(() -> direction(b) == 'S' && direction(a) == 'R');
        b.send("bye\r\u0004");
        await(() -> a.text.toString().equals("bye\r"));
        await(() -> a.links.toString().contains("DISCONNECTED: N0BBB")
                && b.links.toString().contains("DISCONNECTED: N0AAA"));
        a.session.close();
        b.session.close();
    }

    private static char direction(End end) {
        try {
            HostFrameCodec.Frame frame = end.session.sendCommand("OP", 1000).frame;
            return (char) frame.payload[5];
        } catch (IOException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (done.getAsBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        fail("Didn't happen within 5 s");
    }
}
