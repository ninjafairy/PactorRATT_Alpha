package com.pactorratt.alpha.modem.ptc3usb;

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
    /** How many times it calls a station that doesn't answer. */
    static final String TIMEOUT = "MAXERR";
    static final String TONES = "TONES";

    /**
     * Main menu commands that only show their setting when they get no value (manual, chapter 6). Most are only
     * for the debug log. Left out because they act at once: Amtor, BAKup, BAUdot, BOOT, CLr, Connect, CWTerm, DD,
     * Disconnect, FEc, MONitor, PSKTerm, PT, Qrt, RELOad, RESEt, RESTart, Unproto, UPDATE, VERIfy, and the mailbox
     * and menu commands. TR only answers in AMTOR and RTTY. LICENSE is no setting here: it always shows the same.
     *
     * <p>BELL, CWMONI and BRIGHTN do nothing in this modem, but it still has them for older programs, and a backup is
     * of everything.
     */
    private static final List<String> ALL = List.of(VERSION, "MYCALL", "MYSELC", "MYLEVEL", HOST_CHANNEL, "PSKAMPL",
            "FSKAMPL", "APOWER", "EQUALIZE", "TXDELAY", "CSDELAY", "CYCLE", "LISTEN", "CONTYPE", "BOX", "REMOTE",
            "LOCK", "CMSG", "CTEXT", "CWID", "CWSPEED", "CWWEIGHT", "CWMONI", "MARK", "SPACE", TONES, "AQRG",
            "PHASE", "MAXUP", "MAXDOWN", "MAXTRY", "MAXSUM", TIMEOUT, "MODE", "RLE", "UMLAUTS", "PDUPLEX",
            "PDTIMER", "ARX", "ACHECK", "BC", "ADDLF", "BMSG", "SQUELCH", "USOS", "NULL", "LFIGNORE", "LIN", "HCR",
            "BELL", "CHOBELL", "MAIL", "BRIGHTN", "NAVTEX", "ESCCHR", "CTRLCHR", "CHOCHR", "BKCHR", "QRTCHR",
            "STATUS", "TERM", "TNC", "SERBAUD");
    /** Can be personal, so not for the log. */
    static final String CONNECT_TEXT = "CTEXT";
    /** The modem shows these, but there is no telling it back. */
    static final Set<String> ONLY_SHOWN = Set.of("NAVTEX");

    private static final Pattern VALUE = Pattern.compile("^[^\\n]*:\\s*(-?\\d+)");
    /**
     * For the two that are asked while the modem may still show what it hears of others. That can have a number after a
     * colon too, so the line has to have this in it, or be the only one.
     */
    private static final String NAMED = "(?s)(?:%s[^\\n:]*|\\A(?!.*\\n)[^\\n]*):\\s*(\\d+)";
    /** The ones that don't end their first line with a number. Each gives what the command takes to set it. */
    private static final Map<String, Pattern> VALUES = Map.of(
            "LISTEN", Pattern.compile(NAMED.formatted("LISTEN")),
            "LOCK", Pattern.compile(NAMED.formatted("LOCK")),
            "MYCALL", Pattern.compile(">\\s*([^<\\s]*)\\s*<"),
            "MYSELC", Pattern.compile("\\(\\s*([^=)\\s]*)"),
            // The default comes after it on the same line. Above 0 it has a plus.
            "PHASE", Pattern.compile("^[^:]*:\\s*\\+?(-?\\d+)"),
            "CWID", Pattern.compile(":\\s*(\\d+\\s+\\d+)"),
            // The manual calls the factory setting auto, although the speed is fixed (6.85).
            "SERBAUD", Pattern.compile("(?s).*(auto)|(\\d+)"),
            // Several lines about files and messages. There is no one command that sets them all.
            "NAVTEX", Pattern.compile("(?s)(.+)"),
            // Below a line of dashes.
            CONNECT_TEXT, Pattern.compile("(?s)-{5,}\\r(.*?)(?:\\r(?:\\x04 ?)?\\r?)?\\z"));
    /** An answer can be garbled by something heard at the same moment, or by the cable. */
    private static final int TRIES = 3;
    /** Such as {@code #0:A#1:4.0  #2:2.08#3:T#4:0A0A#5:N}. */
    private static final Pattern PROPERTY = Pattern.compile("#(\\d):([^#]*)");

    /** Of the first property (manual, 6.105). I and K aren't in this modem's manual. */
    private static final Map<String, String> MODELS = Map.ofEntries(Map.entry("A", "PTC-II"),
            Map.entry("B", "PTC-IIpro"), Map.entry("C", "PTC-IIe"), Map.entry("D", "PTC-IIex"),
            Map.entry("E", "PTC-IIusb"), Map.entry("F", "PTC-IInet"), Map.entry("H", "DR-7800"),
            Map.entry("I", "DR-7400"), Map.entry("K", "DR-7000"), Map.entry("L", "PTC-IIIusb"),
            Map.entry("T", "PTC-IItrx"));

    /** The one this driver is for. */
    private static final String PTC_3_USB = "L";
    /** Models with a driver of their own, and what the user picks for them. */
    static final Map<String, String> OTHER_DRIVERS = Map.ofEntries(Map.entry("PTC-II", "SCS PTC-II"),
            Map.entry("PTC-IIe", "SCS PTC-IIe"),
            Map.entry("PTC-IIex", "SCS PTC-IIex"),
            Map.entry("PTC-IIpro", "SCS PTC-IIpro"),
            Map.entry("PTC-IIusb", "SCS PTC-IIusb"),
            Map.entry("DR-7800", "SCS P4dragon"),
            Map.entry("DR-7400", "SCS P4dragon"),
            Map.entry("DR-7000", "SCS P4dragon"));

    private final Map<String, String> shown;

    private ModemSettings(Map<String, String> shown) {
        this.shown = shown;
    }

    static ModemSettings read(Terminal terminal, DebugLog debugLog) throws IOException, InterruptedException {
        Map<String, String> shown = new LinkedHashMap<>();
        long started = System.nanoTime();
        for (String command : ALL) {
            String text = terminal.ask(command);
            for (int i = 1; i < TRIES && (command.equals(VERSION) ? text.isEmpty() : value(command, text) == null); i++) {
                debugLog.info(command + " not understood, so asked again");
                text = terminal.ask(command);
            }
            shown.put(command, text);
            debugLog.info(command + ": " + (command.equals(CONNECT_TEXT) ? text.length() + " characters"
                    : text.replace("\n", " | ")));
        }
        debugLog.info(shown.size() + " settings read in " + (System.nanoTime() - started) / 1_000_000 + " ms");
        return new ModemSettings(shown);
    }

    /**
     * What one of them is, the way its command takes it, or null when the modem doesn't show it in a way that is
     * understood.
     */
    static String value(String command, String shown) {
        // With LFIGNORE at 1, as it is in a new modem, each line of the connect text also ends with a line feed.
        String text = command.equals(CONNECT_TEXT) ? shown.replace("\n", "") : shown;
        Matcher found = VALUES.getOrDefault(command, VALUE).matcher(text);
        if (!found.find()) {
            return null;
        }
        if (command.equals(CONNECT_TEXT)) {
            // As it has to be typed: # is a new line.
            return found.group(1).replace('\r', '#');
        }
        if (command.equals("SERBAUD")) {
            return found.group(1) != null ? "AUTO" : found.group(2);
        }
        return found.group(1).strip().replaceAll("\\n", " | ").replaceAll("\\s+", " ");
    }

    /** What it is on the modem right now. */
    static String now(Terminal terminal, String command) throws IOException, InterruptedException {
        String value = null;
        for (int i = 0; i < TRIES && value == null; i++) {
            value = value(command, terminal.ask(command));
        }
        return value;
    }

    /** All that are understood, by their command, in the order they were asked. */
    Map<String, String> values() {
        Map<String, String> values = new LinkedHashMap<>();
        shown.forEach((command, text) -> {
            String value = command.equals(VERSION) ? null : value(command, text);
            if (value != null) {
                values.put(command, value);
            }
        });
        return values;
    }

    /** Null when the modem doesn't say what it is. */
    String model() {
        String letter = property(0);
        return letter == null ? null : MODELS.getOrDefault(letter, "model " + letter);
    }

    boolean isPtc3usb() {
        return PTC_3_USB.equals(property(0));
    }

    String firmware() {
        String version = property(1);
        return version == null ? "" : version;
    }

    /**
     * A PTC-IIIusb always has Pactor-III, and needs no license for it (manual, 6.46). It says so itself, with a V as a
     * license. An N would mean that something here is not as the manual has it, so then the modem is believed: on
     * other models each Pactor-III link without a license uses up one of a few trial links.
     */
    boolean hasPactor3() {
        return !"N".equals(property(5));
    }

    /** Which modem it is, for the user to tell backups apart. @param callsign its own */
    String about(String callsign) {
        return (model() == null ? "PTC-IIIusb" : model()) + " " + firmware()
                + (callsign == null ? "" : ", " + callsign);
    }

    /** The name of the folder for this kind of modem. */
    String folder() {
        return isPtc3usb() || model() == null ? ModemFolder.NAME : model().replaceAll("[^A-Za-z0-9-]", "_");
    }

    /** The channel Pactor is on in Hostmode, or -1. */
    int hostChannel() {
        return number(HOST_CHANNEL, -1);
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
