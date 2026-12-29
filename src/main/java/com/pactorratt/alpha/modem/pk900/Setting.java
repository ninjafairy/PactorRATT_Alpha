package com.pactorratt.alpha.modem.pk900;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One of the TNC's own settings: how Host Mode asks for it, sets it and shows it. Checked against the command table in
 * the firmware of 1 March 1993 ({@code docs/PK232_Pactor_Settings.md}), and otherwise from the manual.
 *
 * @param key   the manual's name, in capitals
 * @param host  its Host Mode mnemonic. For a UBIT or a UCMD, the number too.
 * @param least of a number
 * @param most  of a number, or the longest text
 * @param ports when each radio port has its own, shown as {@code 2/30}. Pactor only uses port 1.
 */
record Setting(String key, String host, Kind kind, int least, int most, boolean ports) {

    enum Kind {
        /** {@code ON} or {@code OFF}. */
        SWITCH,
        NUMBER,
        /** A control character, as {@code $1A}. */
        CHARACTER,
        TEXT,
        CALLSIGN
    }

    static final String CALLSIGN = "MYCALL";
    static final String PACTOR_CALLSIGN = "MYPTCALL";
    static final String WRAP = "ACRDISP";
    /** Which radio ports are on. */
    static final String RADIO = "RADIO";
    static final String MODEM = "MODEM";
    /** How long a call goes on, in seconds. */
    static final String CALL_SECONDS = "ARQTMO";
    /** All firmware with Pactor has it, and no other. */
    static final String PACTOR_SPEED = "PT200";
    static final String COMPRESSION = "PTHUFF";
    static final String ON = "ON";
    static final String OFF = "OFF";

    /** In the order they are read, which is also that of the files. */
    static final List<Setting> ALL = List.of(
            setSwitch("HPOLL", "HP"), number(RADIO, "RA", 0, 2).onEachPort(), callsign(CALLSIGN, "ML").onEachPort(),
            callsign(PACTOR_CALLSIGN, "Mf"), number(MODEM, "Mq", 1, 12).onEachPort(), number("MARK", "Mk", 500, 3000),
            number("SPACE", "Sp", 500, 3000), number("ADELAY", "AD", 1, 9), number("AUDELAY", "AQ", 0, 120).onEachPort(),
            number(CALL_SECONDS, "AO", 0, 250),
            setSwitch(PACTOR_SPEED, "PB"), number("UCMD 0", "UC0", 0, 30), number("UCMD 1", "UC1", 0, 30),
            number("UCMD 2", "UC2", 0, 9), number("UCMD 3", "UC3", 0, 60), number("PTHUFF", "PH", 0, 3),
            setSwitch("RXREV", "RX"), setSwitch("TXREV", "TX"), setSwitch("UBIT 17", "UB17"),
            setSwitch("SQUELCH", "SQ").onEachPort(), setSwitch("UBIT 0", "UB0"), number("ACRRTTY", "AT", 0, 255),
            setSwitch("ALFDISP", "AI"),
            character("ERRCHAR", "ER"), setSwitch("UBIT 9", "UB9"), new Setting("AAB", "AU", Kind.TEXT, 0, 24, false),
            setSwitch("PTROUND", "Pr"),
            // Those the program needs as they are.
            number(WRAP, "AA", 0, 255), setSwitch("EAS", "EA"), setSwitch("WORDOUT", "WO"), setSwitch("TRACE", "TR"),
            setSwitch("WIDESHFT", "WI"), setSwitch("ARXTOR", "Ar"), setSwitch("UBIT 10", "UB10"),
            setSwitch("UBIT 11", "UB11"), character("RECEIVE", "RE"), character("PTOVER", "PV"), character("CWID", "CW"),
            character("HEREIS", "HR"), character("TIME", "TM"), character("CANLINE", "CL"));

    /** In a query's answer the value can come after the name, and have more behind it, such as {@code 4 (40 msec.)}. */
    private static final Pattern NUMBER = Pattern.compile("(?:^|\\s)(\\$[0-9A-Fa-f]{1,2}|\\d{1,4})(?![0-9A-Fa-f])");
    /** Empties a text. The TNC keeps it as this too. */
    private static final String NO_TEXT = "%";
    /**
     * How the TNC shows that it has no {@code MYPTCALL}. Seen on a real PK-232. Sent back like this, it becomes the callsign NONE: only a
     * space empties it.
     */
    private static final String NO_CALLSIGN = "none";
    private static final String EMPTIES_CALLSIGN = " ";

    private static Setting setSwitch(String key, String host) {
        return new Setting(key, host, Kind.SWITCH, 0, 1, false);
    }

    private static Setting number(String key, String host, int least, int most) {
        return new Setting(key, host, Kind.NUMBER, least, most, false);
    }

    private static Setting character(String key, String host) {
        return new Setting(key, host, Kind.CHARACTER, 0, 0x7F, false);
    }

    private static Setting callsign(String key, String host) {
        return new Setting(key, host, Kind.CALLSIGN, 0, 0, false);
    }

    private Setting onEachPort() {
        return new Setting(key, host, kind, least, most, true);
    }

    static Setting named(String key) {
        return ALL.stream().filter(setting -> setting.key.equals(key)).findFirst().orElse(null);
    }

    /** The one this Host command is about, or null. */
    static Setting of(String command) {
        String text = command.replaceFirst("^(..) +", "$1");
        return ALL.stream().filter(setting -> setting.numbered()
                ? text.matches(setting.host + "(?!\\d).*") : text.startsWith(setting.host)).findFirst().orElse(null);
    }

    /** One of many under the same command. */
    private boolean numbered() {
        return host.length() > 2;
    }

    // ---- the TNC's way

    private static final String BETWEEN = "/";

    /** Radio port 1's part. */
    static String first(String value) {
        return value == null ? null : value.split(BETWEEN, 2)[0];
    }

    /** This for radio port 1, and for port 2 what it has. */
    String with(String value, String has) {
        return ports && !value.contains(BETWEEN) && has.contains(BETWEEN) ? value + has.substring(has.indexOf(BETWEEN))
                : value;
    }

    /** What sets it. */
    String command(String value) {
        String[] part = ports ? value.split(BETWEEN, 2) : new String[] {value};
        return host + one(part[0]) + (part.length > 1 ? BETWEEN + one(part[1]) : "");
    }

    private String one(String value) {
        return switch (kind) {
            // With a space before it, as the second of two arguments.
            case SWITCH -> (numbered() ? " " : "") + (value.equals(ON) ? "Y" : "N");
            case NUMBER -> (numbered() ? " " : "") + value;
            case TEXT -> value.isEmpty() ? NO_TEXT : value;
            case CALLSIGN -> value.isEmpty() ? EMPTIES_CALLSIGN : value;
            case CHARACTER -> value;
        };
    }

    /** What the TNC says it is, tidied, or null when that isn't understood. */
    String read(String answer) {
        String[] part = ports ? answer.strip().split(BETWEEN, 2) : new String[] {answer};
        String first = readOne(part[0]);
        String second = part.length > 1 ? readOne(part[1]) : "";
        return first == null || second == null ? null : part.length > 1 ? first + BETWEEN + second : first;
    }

    private String readOne(String answer) {
        String text = answer.strip();
        switch (kind) {
            case SWITCH -> {
                Boolean on = Pk900ModemDriver.onOff(key.replaceFirst(" ", ""), text.replaceFirst("(?i)^(UBIT)? *\\d+ +", ""));
                return on == null ? null : on ? ON : OFF;
            }
            case NUMBER, CHARACTER -> {
                Matcher found = NUMBER.matcher(text);
                if (!found.find()) {
                    return null;
                }
                int number = number(found.group(1));
                return kind == Kind.NUMBER ? String.valueOf(number) : shown(number);
            }
            case TEXT -> {
                return text.equals(NO_TEXT) ? "" : text;
            }
            default -> {
                return saved(text.toUpperCase(Locale.ROOT));
            }
        }
    }

    private static int number(String text) {
        return text.startsWith("$") ? Integer.parseInt(text.substring(1), 16) : Integer.parseInt(text);
    }

    private static String shown(int character) {
        return String.format("$%02X", character);
    }

    /** A value from a file. Test builds up to on-air-test3 wrote no callsign as NONE, and left TNCs with that as theirs. */
    String saved(String value) {
        return kind == Kind.CALLSIGN && NO_CALLSIGN.equalsIgnoreCase(value) ? "" : value;
    }

    // ---- the user's way

    /** What the TNC would show for what the user wrote. Only for what {@link #wrong} has nothing against. */
    String tidy(String value) {
        return switch (kind) {
            case SWITCH -> Boolean.TRUE.equals(Pk900ModemDriver.onOff("", value)) ? ON : OFF;
            case NUMBER -> String.valueOf(number(value));
            case CHARACTER -> shown(number(value));
            case TEXT -> value.equals(NO_TEXT) ? "" : value;
            case CALLSIGN -> value.toUpperCase(Locale.ROOT);
        };
    }

    /** Why the TNC wouldn't take this, or null when it does. */
    String wrong(String value) {
        switch (kind) {
            case SWITCH -> {
                return Pk900ModemDriver.onOff("", value) == null ? "must be ON or OFF." : null;
            }
            case NUMBER, CHARACTER -> {
                if (value.matches("\\d{1,4}|\\$[0-9A-Fa-f]{1,2}") && number(value) >= least && number(value) <= most) {
                    return null;
                }
                return "must be " + allowed() + ".";
            }
            case TEXT -> {
                return value.length() > most ? "can have " + most + " characters at most."
                        : value.chars().allMatch(c -> c >= 0x20 && c < 0x7F) ? null : "can only have plain characters.";
            }
            default -> {
                return null;
            }
        }
    }

    String allowed() {
        return switch (kind) {
            case SWITCH -> "ON or OFF";
            case NUMBER -> least + " to " + most;
            case CHARACTER -> "$00 to $7F";
            case TEXT -> "up to " + most + " characters";
            case CALLSIGN -> "";
        };
    }
}
