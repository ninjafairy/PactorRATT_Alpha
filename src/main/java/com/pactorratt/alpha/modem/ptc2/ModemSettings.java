package com.pactorratt.alpha.modem.ptc2;

import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Everything the modem shows about its settings at its prompt. */
final class ModemSettings {

    private static final String VERSION = "VERSION #";
    private static final String HOST_CHANNEL = "PTCHN";
    private static final String TIMEOUT = "MAXERR";

    /**
     * Main menu commands that only show their setting when they get no value (manual, chapter 6). Most are only
     * for the debug log. Left out because they act at once: Amtor, BAUdot, BOOT, CLr, Connect, CWTerm, DD,
     * Disconnect, FEc, Gate, MONitor, PSKTerm, PT, Qrt, RELOad, RESEt, RESTart, Unproto, UPDATE, VERIfy, and the
     * mailbox and menu commands. TR only answers in AMTOR and RTTY. LICENSE shows the license key, and VERSION #
     * says whether there is one.
     */
    private static final List<String> ALL = List.of(VERSION, "MYCALL", "MYSELC", "MYLEVEL", HOST_CHANNEL, "PSKAMPL",
            "FSKAMPL", "APOWER", "EQUALIZE", "TXDELAY", "CSDELAY", "CYCLE", "LISTEN", "CONTYPE", "BOX", "REMOTE",
            "LOCK", "CMSG", "CTEXT", "CWID", "CWSPEED", "CWWEIGHT", "CWMONI", "MARK", "SPACE", "TONES", "AQRG",
            "PHASE", "MAXUP", "MAXDOWN", "MAXTRY", "MAXSUM", TIMEOUT, "MODE", "RLE", "UMLAUTS", "PDUPLEX",
            "PDTIMER", "ARX", "ACHECK", "BC", "ADDLF", "BMSG", "SQUELCH", "USOS", "NULL", "LFIGNORE", "LIN", "HCR",
            "BELL", "CHOBELL", "MAIL", "BRIGHTN", "NAVTEX", "ESCCHR", "CTRLCHR", "CHOCHR", "BKCHR", "QRTCHR",
            "STATUS", "TERM", "TNC", "SERBAUD");
    /** Can be personal, so not for the log. */
    static final String CONNECT_TEXT = "CTEXT";

    private static final Pattern VALUE = Pattern.compile("^[^\\n]*:\\s*(-?\\d+)");
    private static final Pattern CALLSIGN = Pattern.compile(">\\s*([^<\\s]*)\\s*<");
    /** Such as {@code #0:A#1:4.0  #2:2.08#3:T#4:0A0A#5:N}. */
    private static final Pattern PROPERTY = Pattern.compile("#(\\d):([^#]*)");

    /** Of the first property (manual, 6.106). */
    private static final Map<String, String> MODELS = Map.of("A", "PTC-II", "B", "PTC-IIpro", "C", "PTC-IIe",
            "D", "PTC-IIex", "E", "PTC-IIusb", "F", "PTC-IInet", "H", "DR-7800", "L", "PTC-IIIusb");

    /** Those the driver has been tried with: the PTC-II and the PTC-IIe. */
    private static final Set<String> TESTED = Set.of("A", "C");

    private final Map<String, String> shown;

    private ModemSettings(Map<String, String> shown) {
        this.shown = shown;
    }

    static ModemSettings read(Terminal terminal, DebugLog debugLog) throws IOException, InterruptedException {
        Map<String, String> shown = new LinkedHashMap<>();
        long started = System.nanoTime();
        for (String command : ALL) {
            String text = terminal.ask(command);
            shown.put(command, text);
            debugLog.info(command + ": " + (command.equals(CONNECT_TEXT) ? text.length() + " characters"
                    : text.replace("\n", " | ")));
        }
        debugLog.info(shown.size() + " settings read in " + (System.nanoTime() - started) / 1_000_000 + " ms");
        return new ModemSettings(shown);
    }

    /** What one of them is now, or null when the modem doesn't show it in a way that is understood. */
    static String value(Setting setting, String shown) {
        Matcher found = (setting == Setting.CALLSIGN ? CALLSIGN : VALUE).matcher(shown);
        return found.find() ? found.group(1) : null;
    }

    String value(Setting setting) {
        return value(setting, shown.get(setting.command));
    }

    /** Null when the modem doesn't say what it is. */
    String model() {
        String letter = property(0);
        return letter == null ? null : MODELS.getOrDefault(letter, "model " + letter);
    }

    boolean isTested() {
        String letter = property(0);
        return letter != null && TESTED.contains(letter);
    }

    String firmware() {
        String version = property(1);
        return version == null ? "" : version;
    }

    /** For Pactor-III. Without one, each such link uses up one of the modem's few trial links. */
    boolean licensed() {
        return "V".equals(property(5));
    }

    /** The channel Pactor is on in Hostmode, or -1. */
    int hostChannel() {
        return number(HOST_CHANNEL, -1);
    }

    /** How many times it calls a station that doesn't answer, or -1. */
    int timeout() {
        return number(TIMEOUT, -1);
    }

    private int number(String command, int unknown) {
        Matcher found = VALUE.matcher(shown.get(command));
        return found.find() ? Integer.parseInt(found.group(1)) : unknown;
    }

    private String property(int number) {
        Matcher found = PROPERTY.matcher(shown.get(VERSION));
        while (found.find()) {
            if (found.group(1).equals(String.valueOf(number))) {
                return found.group(2).strip();
            }
        }
        return null;
    }
}
