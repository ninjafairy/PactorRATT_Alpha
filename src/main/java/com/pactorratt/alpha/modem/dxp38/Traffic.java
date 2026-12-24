package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.modem.TrafficReader;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One line for each command, report and piece of text for the Debug Monitor, with everything that belongs to it.
 *
 * <p>The driver asks every few seconds what the lights show. That is left out, and so is the answer, unless it is a new
 * one.
 */
final class Traffic implements TrafficReader {

    /** Text goes to the modem three characters at a time, which would be a line each. */
    private static final int TEXT_LINE = 24;

    /** What was last sent behind each command, by its number. */
    private final Map<Integer, String> sentWith = new HashMap<>();
    private ReportReader reader = newReader();
    /** Received, and not complete yet. */
    private final ByteArrayOutputStream coming = new ByteArrayOutputStream();
    /** A complete report. A word that isn't news belongs to it too, such as {@code $8000}. */
    private final ByteArrayOutputStream whole = new ByteArrayOutputStream();
    private final ByteArrayOutputStream sentText = new ByteArrayOutputStream();
    private byte[] lights = {};
    /** The report that the last byte completed, or null. */
    private Report done;

    @Override
    public synchronized List<byte[]> read(boolean transmit, byte[] bytes) {
        List<byte[]> messages = new ArrayList<>();
        if (transmit) {
            sent(bytes, messages);
        } else {
            for (byte b : bytes) {
                received(b, messages);
            }
        }
        return messages;
    }

    @Override
    public synchronized List<byte[]> quiet() {
        List<byte[]> messages = new ArrayList<>();
        take(whole, messages);
        take(coming, messages);
        reader = newReader();
        return messages;
    }

    private ReportReader newReader() {
        return new ReportReader(code -> sentWith.getOrDefault(code, ""));
    }

    private void sent(byte[] bytes, List<byte[]> messages) {
        if ((bytes[0] & 0xFF) != Command.WORD) {
            sentText.writeBytes(bytes);
            if (sentText.size() >= TEXT_LINE || bytes[bytes.length - 1] == '\r') {
                take(sentText, messages);
            }
            return;
        }
        take(sentText, messages);
        sentWith.put(bytes[1] & 0xFF, SerialLine.behind(bytes));
        if (!Arrays.equals(bytes, Command.LIGHTS.bytes())) {
            messages.add(bytes);
        }
    }

    private void received(byte b, List<byte[]> messages) {
        if (reader.idle()) {
            // A word ends the text before it, and text ends a report.
            take((b & 0xFF) == Command.WORD ? coming : whole, messages);
        }
        coming.write(b);
        done = null;
        reader.read(new byte[] {b}, 1, report -> done = report.code() < Report.TEXT ? report : done);
        if (done == null) {
            return;
        }
        byte[] message = coming.toByteArray();
        coming.reset();
        if (done.code() != Report.END) {
            take(whole, messages);
        }
        if (done.code() == Command.LIGHTS.code) {
            if (Arrays.equals(message, lights)) {
                return;
            }
            lights = message;
        }
        whole.writeBytes(message);
    }

    private static void take(ByteArrayOutputStream from, List<byte[]> messages) {
        if (from.size() > 0) {
            messages.add(from.toByteArray());
            from.reset();
        }
    }
}
