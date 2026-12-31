package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.OpmodeParser;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the program sent in a capture, in order, under the action that caused it. Two correct runs
 * give the same script, though their captures differ:
 * <ul>
 * <li>{@code OP} polls depend on timing, so they are left out.
 * <li>Abort repeats {@code TC}, {@code RC} until the link is down, so repeats count once.
 * <li>The same for a PTC-II: its polls are left out, and a repeated {@code #DD} counts once.
 * <li>The PD bug check sends 32 random characters, so only their number is kept.
 * <li>A PTC-II's settings are read one by one, which counts as one step.
 * <li>So are a PK-232's.
 * <li>Callsigns become {@code {A}} and {@code {B}}, so runs with other callsigns compare. The one a PTC-II had
 *     before is {@code {own}}.
 * <li>Buttons and menus have the names they have now, also in a recording from before they were renamed.
 * </ul>
 */
final class CaptureScript {

    /** Of each packet to a PTC-II: channel, code, length, the data and a CRC follow. */
    private static final String PTC2_HEADER = "AA AA ";
    /** Only shows a setting of the PTC-II. Changing one takes a value too. RESTART is an action, on a PK-232 too. */
    private static final Pattern PTC2_QUESTION = Pattern.compile("raw (?!RESTART)[A-Z]+(?: #)?\\\\r");
    private static final String PTC2_READING = "raw settings read\\r";
    /** The Host mnemonics of the settings of a PK-232 and a PK-900. */
    private static final String PK232_SETTINGS = "cmd (?:HP|ML|Mf|AD|AQ|AO|PB|UC\\d|PH|RX|TX|UB(?:0|9|1[017])|RA|Mq|Mk|Sp|SQ|AT|AI|ER|AU"
            + "|Pr|AA|EA|WO|TR|WI|Ar|RE|PV|CW|HR|TM|CL)";
    private static final Pattern PK232_QUESTION = Pattern.compile(PK232_SETTINGS);
    private static final Pattern PK232_SETTING = Pattern.compile(PK232_SETTINGS + ".*");
    private static final String PK232_READING = "cmd settings read";
    /** Off for the PD bug check, and on again. Old recordings are from when it was always off. */
    private static final Pattern PK232_COMPRESSION = Pattern.compile("cmd PH\\d");
    /** The buttons and popups that were renamed after 0.0.123. */
    private static final Map<String, String> RENAMED = Map.ofEntries(
            Map.entry("main: press Begin ARQ", "main: press Call (ARQ)"),
            Map.entry("main: press FEC/Monitor", "main: press Monitor (FEC)"),
            Map.entry("arq: press CHO after traffic", "arq: press Change over when sent"),
            Map.entry("arq: press Dump traffic & CHO NOW!", "arq: press Change over now!"),
            Map.entry("arq: press Canned CHO", "arq: press Canned changeover"),
            Map.entry("arq: press Disc. when finished", "arq: press Disconnect when sent"),
            Map.entry("arq: press Canned text disc.", "arq: press Canned disconnect"),
            Map.entry("arq: press Disconnect", "arq: press Disconnect anyway"),
            Map.entry("arq: press Seize", "arq: press Seize link"),
            Map.entry("arq: press disable mailbox", "arq: press Disable mailbox"),
            Map.entry("dialog:Custom FEC: press OK", "dialog:Custom FEC: press Save"),
            Map.entry("dialog:New TNC firmware: press OK", "dialog:New modem firmware: press OK"),
            Map.entry("dialog:TNC connection failed: press OK", "dialog:Modem connection failed: press OK"));
    private static final String OLD_MENU = "menu: TNC > ";
    /** Is gone, because Send FEC takes the text out of Compose itself. */
    private static final String OLD_FEC_SEND = "fec: press Send";
    private static final Pattern PTC2_VERSION = Pattern.compile("#0:(\\w+)#1:(\\S+)[^\\r]*#5:(\\w)");

    private CaptureScript() {
    }

    private static String withItsNewName(String action) {
        return action.startsWith(OLD_MENU) ? "menu: Modem > " + action.substring(OLD_MENU.length())
                : RENAMED.getOrDefault(action, action);
    }

    /**
     * Whether this is one of the questions the PTC-II driver asks all the time. How often it asks what is left, with {@code L}
     * and {@code %T} after a changeover, depends on timing too. {@code %T} also finds the channel at connect.
     */
    static boolean isPtc2Poll(byte[] sent) {
        return sent.length > 7 && sent[0] == (byte) 0xAA && sent[1] == (byte) 0xAA && (sent[3] & 1) == 1
                && (sent[4] <= 1 && sent[5] == 'G' || sent[4] == 0 && sent[5] == 'L'
                || sent[4] == 1 && sent[5] == '%' && sent[6] == 'T');
    }

    /** What is right for the modem that isn't told apart here, a CRC or a repeat, is checked elsewhere. */
    private static String describePtc2(byte[] packet) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int i = 2; i < packet.length; i++) {
            body.write(packet[i]);
            if (packet[i] == (byte) 0xAA) {
                i++;
            }
        }
        byte[] got = body.toByteArray();
        StringBuilder text = new StringBuilder();
        for (int i = 3; i < got.length - 2; i++) {
            text.append(show(got[i]));
        }
        return ((got[1] & 1) == 1 ? "cmd " : "text ") + text;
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
                if (!part[2].equals(OLD_FEC_SEND)) {
                    out.add("== " + withItsNewName(part[2]));
                }
            } else if (part[1].equals(CaptureLog.TX) && part[2].startsWith(PTC2_HEADER)) {
                endRaw(raw, out);
                byte[] packet = HexFormat.ofDelimiter(" ").parseHex(part[2]);
                if (!isPtc2Poll(packet)) {
                    out.add(describePtc2(packet));
                }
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
            String told = line.replace(callA, "{A}").replace(callB, "{B}");
            // How many it has read when a connect is cancelled is only a matter of time.
            if (PTC2_QUESTION.matcher(told).matches()) {
                int n = result.size();
                // One more can be on its way when a connect is cancelled.
                boolean cancelled = n > 1 && result.getLast().startsWith("== ") && result.get(n - 2).equals(PTC2_READING);
                if (!cancelled && (n == 0 || !result.getLast().equals(PTC2_READING))) {
                    result.add(PTC2_READING);
                }
                continue;
            }
            if (PK232_QUESTION.matcher(told).matches()) {
                if (result.isEmpty() || !result.getLast().equals(PK232_READING)) {
                    result.add(PK232_READING);
                }
                continue;
            }
            // The PTC-II gets its own callsign back at disconnect, which is another one on each modem.
            result.add(told.matches("cmd I [^{]+") ? "cmd I {own}" : told);
        }
        return withoutRepeatedAborts(result);
    }

    /**
     * The TNC's firmware fingerprint, such as {@code 95 09 13 C2}, from the last time the program
     * read it. For a PTC-II, its model letter, version and license. Empty when the capture has none.
     */
    static String firmware(String capture) {
        StringBuilder received = new StringBuilder();
        HostFrameCodec.FrameParser parser = new HostFrameCodec.FrameParser();
        List<String> bytes = new ArrayList<>();
        for (String line : capture.split("\n")) {
            String[] part = line.strip().split(" ", 3);
            if (part.length < 3 || !part[1].equals(CaptureLog.RX)) {
                continue;
            }
            for (byte b : HexFormat.ofDelimiter(" ").parseHex(part[2])) {
                received.append((char) (b & 0xFF));
                HostFrameCodec.Frame frame = parser.feed(b);
                String reply = frame == null ? "" : new String(frame.payload, StandardCharsets.US_ASCII);
                if (reply.startsWith("MM$")) {
                    bytes.add(reply.substring(3));
                }
            }
        }
        Matcher ptc2 = PTC2_VERSION.matcher(received);
        if (ptc2.find()) {
            return ptc2.group(1) + " " + ptc2.group(2) + " " + ptc2.group(3);
        }
        return bytes.size() < 4 ? "" : String.join(" ", bytes.subList(bytes.size() - 4, bytes.size()));
    }

    /**
     * Without what sets up a PK-232 and puts its own settings back. Up to 0.0.122 the program always sent the same,
     * and nothing at a disconnect. Since then it depends on what the TNC has. So a recording from before can only be
     * compared without that, and has to be when either of the two is one.
     */
    static List<String> withoutSetUp(List<String> script) {
        List<String> out = new ArrayList<>();
        boolean settingUp = false;
        for (int i = 0; i < script.size(); i++) {
            String line = script.get(i);
            if (PK232_COMPRESSION.matcher(line).matches()) {
                // It is read back too.
                i += i + 1 < script.size() && script.get(i + 1).equals(PK232_READING) ? 1 : 0;
                continue;
            }
            settingUp = line.equals("cmd MM") || settingUp && !line.startsWith("== ");
            if (line.equals("cmd HON")) {
                while (!out.isEmpty() && PK232_SETTING.matcher(out.getLast()).matches() || !out.isEmpty()
                        && out.getLast().equals(PK232_READING)) {
                    out.removeLast();
                }
            }
            if (!settingUp || !PK232_SETTING.matcher(line).matches() && !line.equals(PK232_READING)) {
                out.add(line);
            }
        }
        return out;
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
            if (n >= 1 && script.get(i).equals("cmd #DD") && out.getLast().equals("cmd #DD")) {
                continue;
            }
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
