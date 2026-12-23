package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.OpmodeParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

/**
 * One station's capture file, one line per event in the order it happened:
 *
 * <pre>
 * 2026-12-22T14:25:38.286 TX 01 4F 54 43 17      bytes the program sent
 * 2026-12-22T14:25:38.301 RX 01 4F 54 43 00 17   bytes the TNC sent, split as they arrived
 * 2026-12-22T14:25:38.250 DO arq: press Seize    what the script did
 * 2026-12-22T14:25:38.320 UI notice: Seize — sent.
 * </pre>
 *
 * Both stations run on one PC, so their times can be compared.
 */
final class CaptureLog implements AutoCloseable {

    static final String TX = "TX";
    static final String RX = "RX";
    static final String DO = "DO";
    static final String UI = "UI";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final Writer out;
    private volatile long lastCommandNanos = System.nanoTime();

    CaptureLog(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        out = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    void sent(byte[] data) {
        if (!OpmodeParser.isCompleteOpmodeBlock(data) && !CaptureScript.isPtc2Poll(data)) {
            lastCommandNanos = System.nanoTime();
        }
        line(TX, HostFrameCodec.toHex(data));
    }

    void received(byte[] data, int length) {
        line(RX, HostFrameCodec.toHex(Arrays.copyOf(data, length)));
    }

    void action(String text) {
        line(DO, text);
    }

    void shown(String text) {
        line(UI, text);
    }

    /** How long since the program last sent anything other than a poll. */
    long quietMillis() {
        return (System.nanoTime() - lastCommandNanos) / 1_000_000;
    }

    private synchronized void line(String kind, String text) {
        try {
            out.write(LocalDateTime.now().format(TIME) + " " + kind + " "
                    + text.replace("\r", "\\r").replace("\n", "\\n") + "\n");
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write the capture", e);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        out.close();
    }
}
