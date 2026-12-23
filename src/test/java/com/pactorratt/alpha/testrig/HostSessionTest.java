package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.modem.pk232.HostEvent;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.HostSession;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The PK-232 Host Mode session on a fake port. */
class HostSessionTest {

    static final PortSettings PORT = new PortSettings("SIM", 9600, 8, 1, "NONE", "NONE");

    @TempDir
    Path folder;
    private ScriptedLink link;
    private HostSession session;

    private HostSession open(Function<byte[], byte[]> script) throws IOException {
        link = new ScriptedLink(script);
        session = new HostSession(new DebugLog(folder), link);
        session.open(PORT);
        return session;
    }

    @AfterEach
    void close() {
        session.close();
    }

    @Test
    void commandIsFramedAndReturnsItsOwnReply() throws Exception {
        // A reply to something else comes first and must be skipped.
        open(sent -> join(frame(0x4F, "OPPN1R1000"), ScriptedLink.ack(sent)));
        assertTrue(session.sendCommand("TC", 1000).ok());
        assertArrayEquals(new byte[] {0x01, 0x4F, 'T', 'C', 0x17}, link.written().get(0));
    }

    @Test
    void commandWithoutAReplyFails() throws Exception {
        open(sent -> null);
        IOException e = assertThrows(IOException.class, () -> session.sendCommand("TC", 100));
        assertTrue(e.getMessage().contains("TC"), e.getMessage());
    }

    @Test
    void longTextGoesInBlocksEachWaitingForItsAck() throws Exception {
        byte[] ack = HostFrameCodec.encodeBlock(HostFrameCodec.CTL_DATA_ACK, new byte[] {'X', 'X', 0});
        open(sent -> ack);
        session.sendData(0, "x".repeat(700).getBytes(StandardCharsets.US_ASCII), 1000);
        // SOH, CTL and ETB around 330, 330 and 40 characters.
        assertEquals(java.util.List.of(333, 333, 43), link.written().stream().map(b -> b.length).toList());
    }

    @Test
    void refusedTextFails() throws Exception {
        open(sent -> frame(HostFrameCodec.CTL_DATA_ACK, "XXW"));
        assertThrows(IOException.class, () -> session.sendData(0, new byte[] {'x'}, 1000));
    }

    @Test
    void unpluggedPortIsReportedAndClosed() throws Exception {
        open(sent -> null);
        CompletableFuture<String> error = new CompletableFuture<>();
        session.addListener(e -> {
            if (e.type() == HostEvent.Type.ERROR) {
                error.complete(e.message());
            }
        });
        link.unplug("Read error on COM9");
        assertEquals("Read error on COM9", error.get(2, TimeUnit.SECONDS));
        assertFalse(session.isOpen());
    }

    private static byte[] frame(int ctl, String payload) {
        return HostFrameCodec.encodeBlock(ctl, payload.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] join(byte[] a, byte[] b) {
        byte[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
