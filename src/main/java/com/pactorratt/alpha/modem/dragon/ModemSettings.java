package com.pactorratt.alpha.modem.dragon;

import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Everything the modem shows about its settings at its prompt. One that it doesn't have is left out. */
final class ModemSettings {

    /** Always gives the P4dragon's own model, whatever its compatibility mode (manual, Version). */
    private static final String OWN_VERSION = "VERSION ##";
    /** Every SCS modem has this one. In the second compatibility mode a P4dragon calls itself a PTC-II here. */
    private static final String VERSION = "VERSION #";
    private static final Set<String> VERSIONS = Set.of(OWN_VERSION, VERSION);
    private static final String HOST_CHANNEL = "PTCHN";
    /** How many times it calls a station that doesn't answer. {@code MAXError} in the manual. */
    static final String TIMEOUT = "MAXERR";
    /** The PTC-II compatibility mode. Only a P4dragon has it. */
    static final String COMPATIBILITY = "PTCCOMP";
    /** The highest Pactor level. */
    static final String LEVEL = "MYLEVEL";
    /** The tones a link starts with. Pactor-III and Pactor-4 need one above 2. */
    static final String TONES = "TONES";

    /**
     * Main menu commands that only show their setting when they get no value. They are those a PTC-II has, and the ones
     * of the P4dragon's own that matter for Pactor. Many are not in its manual, which says that those have no function
     * any more, but a real DR-7800 still listed all of them (NUL without its second L), and backups have them.
     *
     * <p>PTCCOMP comes before MYLEVEL, because what a 3 there means depends on it.
     *
     * <p>Left out because they act at once: Amtor, BAUdot, BOOT, CLr, Connect, CWTerm, DD, Disconnect, FEc, Gate, LAP,
     * MONitor, OFF, PMONitor, PSKTerm, PT, Qrt, RELOad, RESEt, RESTart, SAP, Unproto, UPDATE, VERIfy, and the mailbox
     * and menu commands. LICENSE shows the license key, and the versions say whether there is one.
     */
    private static final List<String> ALL = List.of(
            OWN_VERSION, VERSION, COMPATIBILITY, "MYCALL", "MYSELC", LEVEL, HOST_CHANNEL, "PSKAMPL", "FSKAMPL",
            "APOWER", "EQUALIZE", "TXDELAY", "CSDELAY", "CYCLE", "LISTEN", "CONTYPE", "CONINTEGRITY", "ANOTCH", "BOX",
            "REMOTE", "LOCK", "CMSG", "CTEXT", "CWID", "CWSPEED", "CWWEIGHT", "CWMONI", "MARK", "SPACE", TONES,
            "AQRG", "PHASE", "MAXUP", "MAXDOWN", "MAXTRY", "MAXSUM", TIMEOUT, "MODE", "RLE", "UMLAUTS", "PDUPLEX",
            "PDTIMER", "ARX", "ACHECK", "BC", "ADDLF", "BMSG", "SQUELCH", "USOS", "NUL", "LFIGNORE", "LIN", "HCR",
            "BELL", "CHOBELL", "MAIL", "BRIGHTN", "NAVTEX", "ESCCHR", "CTRLCHR", "CHOCHR", "BKCHR", "QRTCHR",
            "STATUS", "TERM", "TNC", "SERBAUD");
    /** Can be personal, so not for the log. */
    static final String CONNECT_TEXT = "CTEXT";
    /**
     * The modem may show these, but isn't told them back. For NAVTEX there is no one command. The speed of the port
     * must stay what it is, because on USB nothing else works.
     */
    static final Set<String> ONLY_SHOWN = Set.of("NAVTEX", "SERBAUD");

    /** How the modem answers a command it doesn't have, or doesn't understand. */
    private static final String MISTAKE = "ERROR";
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
            // Nobody has seen its answer yet, so any 0, 1 or 2 that stands alone will do. The last one counts.
            COMPATIBILITY, Pattern.compile("^[^\\n]*(?<![\\w-])([0-2])(?![\\w-])"),
            "MYCALL", Pattern.compile(">\\s*([^<\\s]*)\\s*<"),
            "MYSELC", Pattern.compile("\\(\\s*([^=)\\s]*)"),
            // The default comes after it on the same line. Above 0 it has a plus.
            "PHASE", Pattern.compile("^[^:]*:\\s*\\+?(-?\\d+)"),
            "CWID", Pattern.compile(":\\s*(\\d+\\s+\\d+)"),
            "SERBAUD", Pattern.compile("(?s).*(auto)|(\\d+)"),
            // Several lines about files and messages. There is no one command that sets them all.
            "NAVTEX", Pattern.compile("(?s)(.*NAVTEX.*)"),
            // Below a line of dashes.
            CONNECT_TEXT, Pattern.compile("(?s)-{5,}\\r(.*?)(?:\\r(?:\\x04 ?)?\\r?)?\\z"));
    /** An answer can be garbled by something heard at the same moment, or by the cable. */
    private static final int TRIES = 3;
    /** Such as {@code #0:H#1:2.40.00#2:1.20#3:N#4:5A0A#5:V}. */
    private static final Pattern PROPERTY = Pattern.compile("#(\\d):([^#]*)");

    /** Of the first property (manual, Version). */
    private static final Map<String, String> MODELS = Map.ofEntries(Map.entry("A", "PTC-II"),
            Map.entry("B", "PTC-IIpro"), Map.entry("C", "PTC-IIe"), Map.entry("D", "PTC-IIex"),
            Map.entry("E", "PTC-IIusb"), Map.entry("F", "PTC-IInet"), Map.entry("H", "DR-7800"),
            Map.entry("I", "DR-7400"), Map.entry("K", "DR-7000"), Map.entry("L", "PTC-IIIusb"),
            Map.entry("T", "PTC-IItrx"));

    /** The ones this driver is for. */
    private static final Set<String> DRAGONS = Set.of("H", "I", "K");
    /** Models with a driver of their own, and what the user picks for them. */
    static final Map<String, String> OTHER_DRIVERS = Map.ofEntries(Map.entry("PTC-II", "SCS PTC-II"),
            Map.entry("PTC-IIe", "SCS PTC-IIe"),
            Map.entry("PTC-IIex", "SCS PTC-IIex"),
            Map.entry("PTC-IIpro", "SCS PTC-IIpro"),
            Map.entry("PTC-IIusb", "SCS PTC-IIusb"),
            Map.entry("PTC-IIIusb", "SCS PTC-IIIusb"));

    private final Map<String, String> shown;

    private ModemSettings(Map<String, String> shown) {
        this.shown = shown;
    }

    static ModemSettings read(Terminal terminal, DebugLog debugLog) throws IOException, InterruptedException {
        Map<String, String> shown = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        long started = System.nanoTime();
        for (String command : ALL) {
            String text = terminal.ask(command);
            for (int i = 1; i < TRIES && isGarbled(command, text); i++) {
                debugLog.info(command + " not understood, so asked again");
                text = terminal.ask(command);
            }
            shown.put(command, text);
            debugLog.info(command + ": " + (command.equals(CONNECT_TEXT) ? text.length() + " characters"
                    : text.replace("\n", " | ")));
            if (!VERSIONS.contains(command) && value(command, text) == null) {
                missing.add(command);
            }
        }
        debugLog.info(shown.size() - VERSIONS.size() - missing.size() + " settings read in "
                + (System.nanoTime() - started) / 1_000_000 + " ms");
        if (!missing.isEmpty()) {
            debugLog.info("This modem doesn't show these, so they are left alone: " + String.join(", ", missing));
        }
        return new ModemSettings(shown);
    }

    /** False for a command the modem doesn't have. It says so, and would only say it again. */
    private static boolean isGarbled(String command, String text) {
        return VERSIONS.contains(command) ? text.isEmpty() : value(command, text) == null && !text.contains(MISTAKE);
    }

    /**
     * What one of them is, the way its command takes it, or null when the modem doesn't show it in a way that is
     * understood.
     */
    static String value(String command, String shown) {
        // With LFIGNORE at 1, as it is in a new modem, each line of the connect text also ends with a line feed.
        String text = command.equals(CONNECT_TEXT) ? shown.replace("\n", "") : shown;
        Matcher found = VALUES.getOrDefault(command, VALUE).matcher(text);
        if (!found.find() || !command.equals(CONNECT_TEXT) && text.contains(MISTAKE)) {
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

    /** What it is on the modem right now. Null when that can't be made out. */
    static String now(Terminal terminal, String command) throws IOException, InterruptedException {
        String text = "";
        for (int i = 0; i == 0 || i < TRIES && isGarbled(command, text); i++) {
            text = terminal.ask(command);
        }
        return value(command, text);
    }

    /** All that are understood, by their command, in the order they were asked. */
    Map<String, String> values() {
        Map<String, String> values = new LinkedHashMap<>();
        shown.forEach((command, text) -> {
            String value = VERSIONS.contains(command) ? null : value(command, text);
            if (value != null) {
                values.put(command, value);
            }
        });
        return values;
    }

    /**
     * One of the models this driver is for. If the modem gives another letter it can still be one, with an older
     * firmware that doesn't know {@code VERSION ##}. Then the compatibility mode tells, because no PTC has that.
     */
    boolean isDragon() {
        String letter = property(0);
        return letter != null && DRAGONS.contains(letter) || value(COMPATIBILITY, shown.get(COMPATIBILITY)) != null;
    }

    /** Such as DR-7800. Null when the modem doesn't say what it is. */
    String model() {
        String letter = property(0);
        return isDragon() && (letter == null || !DRAGONS.contains(letter)) ? "P4dragon"
                : letter == null ? null : MODELS.getOrDefault(letter, "model " + letter);
    }

    String firmware() {
        String version = property(1);
        return version == null ? "" : version;
    }

    /** The manual calls this one the license for PACTOR-3. */
    boolean licensed() {
        return "V".equals(property(5));
    }

    /** Which modem it is, for the user to tell backups apart. @param callsign its own */
    String about(String callsign) {
        return name() + (callsign == null ? "" : ", " + callsign);
    }

    /** The model and its firmware. */
    String name() {
        return ((model() == null ? "P4dragon" : model()) + " " + firmware()).strip();
    }

    /** The name of the folder for this kind of modem. */
    String folder() {
        return isDragon() || model() == null ? ModemFolder.NAME : model().replaceAll("[^A-Za-z0-9-]", "_");
    }

    /** The channel Pactor is on in Hostmode, or -1. */
    int hostChannel() {
        String channel = value(HOST_CHANNEL, shown.get(HOST_CHANNEL));
        return channel == null ? -1 : Integer.parseInt(channel);
    }

    /** From the P4dragon's own answer if it has one, because the other can be made up for old programs. */
    private String property(int number) {
        for (String version : List.of(OWN_VERSION, VERSION)) {
            Matcher found = PROPERTY.matcher(shown.get(version));
            while (found.find()) {
                if (found.group(1).equals(String.valueOf(number))) {
                    return found.group(2).strip();
                }
            }
        }
        return null;
    }
}
