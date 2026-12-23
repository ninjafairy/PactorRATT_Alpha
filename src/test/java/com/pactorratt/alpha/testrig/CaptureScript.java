package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.OpmodeParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * What the program sent in a capture, in order, under the action that caused it. Two correct runs
 * give the same script, though their captures differ:
 * <ul>
 * <li>{@code OP} polls depend on timing, so they are left out.
 * <li>Abort repeats {@code TC}, {@code RC} until the link is down, so repeats count once.
 * <li>The PD bug check sends 32 random characters, so only their number is kept.
 * <li>Callsigns become {@code {A}} and {@code {B}}, so runs with other callsigns compare.
 * </ul>
 */
final class CaptureScript {

    private CaptureScript() {
    }

    static List<String> of(String capture, String callA, String callB) {
        List<String> out = new ArrayList<>();
        HostFrameCodec.FrameParser parser = new HostFrameCodec.FrameParser();
        StringBuilder raw = new StringBuilder();
        for (String line : capture.split("\n")) {
            String[] part = line.strip().split(" ", 3);
            if (part.length < 3) {
                continue;
            }
            if (part[1].equals(CaptureLog.DO)) {
                endRaw(raw, out);
                out.add("== " + part[2]);
            } else if (part[1].equals(CaptureLog.TX)) {
                for (byte b : HexFormat.ofDelimiter(" ").parseHex(part[2])) {
                    if (parser.awaitingSoh() && b != HostFrameCodec.SOH) {
                        raw.append(show(b));
                        if (b == '\r' || b == '*') {
                            endRaw(raw, out);
                        }
                        continue;
                    }
                    endRaw(raw, out);
                    HostFrameCodec.Frame frame = parser.feed(b);
                    if (frame != null && !OpmodeParser.isOpmodeFrame(frame)) {
                        boolean random = !out.isEmpty() && out.getLast().equals("cmd PD1,3");
                        out.add(random ? "data " + frame.payload.length + " random characters and control"
                                : describe(frame));
                    }
                }
            }
        }
        endRaw(raw, out);
        List<String> result = new ArrayList<>();
        for (String line : out) {
            result.add(line.replace(callA, "{A}").replace(callB, "{B}"));
        }
        return withoutRepeatedAborts(result);
    }

    /**
     * The TNC's firmware fingerprint, such as {@code 95 09 13 C2}, from the last time the program
     * read it. Empty when the capture has none.
     */
    static String firmware(String capture) {
        HostFrameCodec.FrameParser parser = new HostFrameCodec.FrameParser();
        List<String> bytes = new ArrayList<>();
        for (String line : capture.split("\n")) {
            String[] part = line.strip().split(" ", 3);
            if (part.length < 3 || !part[1].equals(CaptureLog.RX)) {
                continue;
            }
            for (byte b : HexFormat.ofDelimiter(" ").parseHex(part[2])) {
                HostFrameCodec.Frame frame = parser.feed(b);
                String reply = frame == null ? "" : new String(frame.payload, StandardCharsets.US_ASCII);
                if (reply.startsWith("MM$")) {
                    bytes.add(reply.substring(3));
                }
            }
        }
        return bytes.size() < 4 ? "" : String.join(" ", bytes.subList(bytes.size() - 4, bytes.size()));
    }

    /** The first difference and what follows it, or null when the scripts match. */
    static String difference(List<String> expected, List<String> actual) {
        int i = 0;
        while (i < expected.size() && i < actual.size() && expected.get(i).equals(actual.get(i))) {
            i++;
        }
        if (i == expected.size() && i == actual.size()) {
            return null;
        }
        return "line " + (i + 1) + ": expected " + around(expected, i) + " but got " + around(actual, i);
    }

    private static String around(List<String> script, int i) {
        return i >= script.size() ? "nothing more" : script.subList(i, Math.min(script.size(), i + 3)).toString();
    }

    private static void endRaw(StringBuilder raw, List<String> out) {
        if (!raw.isEmpty()) {
            out.add("raw " + raw);
            raw.setLength(0);
        }
    }

    private static String describe(HostFrameCodec.Frame frame) {
        StringBuilder text = new StringBuilder();
        for (byte b : frame.payload) {
            text.append(show(b));
        }
        return frame.ctl == HostFrameCodec.CTL_GLOBAL
                ? "cmd " + text
                : String.format("data $%02X %s", frame.ctl, text);
    }

    private static String show(byte b) {
        int v = b & 0xFF;
        return v >= 0x20 && v < 0x7F ? new String(new byte[] {b}, StandardCharsets.US_ASCII)
                : v == '\r' ? "\\r" : String.format("<%02X>", v);
    }

    private static List<String> withoutRepeatedAborts(List<String> script) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < script.size(); i++) {
            int n = out.size();
            if (i + 1 < script.size() && n >= 2
                    && script.get(i).equals("cmd TC") && script.get(i + 1).equals("cmd RC")
                    && out.get(n - 2).equals("cmd TC") && out.get(n - 1).equals("cmd RC")) {
                i++;
                continue;
            }
            out.add(script.get(i));
        }
        return out;
    }
}
