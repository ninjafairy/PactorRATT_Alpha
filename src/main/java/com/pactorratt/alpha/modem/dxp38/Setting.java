package com.pactorratt.alpha.modem.dxp38;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A setting of the modem that matters in P-MODE and that the user can change. The modem can't show them, and forgets
 * them when it is switched off. So each is only set when the user wants another value than the
 * standard one, and gets that back at disconnect.
 */
enum Setting {

    SPEED("SPEED", Command.SPEED, 0, 2, "2"),
    MAX_UP("MAX UP", Command.MAX_UP, 1, 255, "3"),
    MAX_DOWN("MAX DOWN", Command.MAX_DOWN, 1, 255, "6"),
    MAX_TRY("MAX TRY", Command.MAX_TRY, 1, 255, "2"),
    MAX_ERRORS("MAX ERRORS", Command.MAX_ERRORS, 10, 255, "80"),
    MEMORY_ARQ("MEMORY ARQ", Command.MEMORY_ARQ, 0, 255, "30"),
    HUFFMAN("HUFFMAN", Command.HUFFMAN_ON, Command.HUFFMAN_OFF, Setting.ON),
    CS_DELAY("CS DELAY", Command.CS_DELAY, 0, 255, "30"),
    CONTROL_DELAY("CONTROL DELAY", Command.CONTROL_DELAY, 0, 255, "50"),
    TRANSMIT_DELAY("TRANSMIT DELAY", Command.TRANSMIT_DELAY, 0, 255, "10"),
    AUDIO_DELAY("AUDIO DELAY", Command.AUDIO_DELAY, 0, 255, "2"),
    /** Two in one, because the modem takes them together and one alone would be a wrong shift. */
    TONES("TONES", Command.TONES, 300, 3_000, "2100 2300"),
    /** As E2005 suggests for P-MODE ({@code $80EB}, 3.4). */
    FILTER("FILTER", Command.FILTER, 0, 2, "2"),
    NORMAL_TONES("NORMAL TONES", Command.NORMAL_TONES_ON, Command.NORMAL_TONES_OFF, Setting.ON),
    FSK_OUTPUT("FSK OUTPUT", Command.FSK_OUTPUT_ON, Command.FSK_OUTPUT_OFF, Setting.ON),
    /** Off at disconnect in any case, because nobody would be there for a call. */
    CONNECT("CONNECT", Command.CONNECT_ENABLE_ON, Command.CONNECT_ENABLE_OFF, Setting.ON),
    /** On in a DXP38 that was just switched on, and so again at disconnect. */
    OVER_IN_TEXT("+? OVER", Command.OVER_IN_TEXT_ON, Command.OVER_IN_TEXT_OFF, Setting.OFF);

    static final String ON = "ON";
    static final String OFF = "OFF";
    /** Pactor's. */
    private static final int SHIFT = 200;
    private static final Pattern TWO = Pattern.compile("(\\d{3,4}) (\\d{3,4})");

    /** Its name in HAL's document, in capitals. */
    final String key;
    /** What it has when the driver has set it up and the user wants nothing else. */
    final String standard;
    private final Command command;
    /** Null when it isn't a switch. */
    private final Command off;
    private final int least;
    private final int most;

    Setting(String key, Command on, Command off, String standard) {
        this(key, on, off, 0, 1, standard);
    }

    Setting(String key, Command command, int least, int most, String standard) {
        this(key, command, null, least, most, standard);
    }

    Setting(String key, Command command, Command off, int least, int most, String standard) {
        this.key = key;
        this.command = command;
        this.off = off;
        this.least = least;
        this.most = most;
        this.standard = standard;
    }

    static Setting named(String key) {
        for (Setting setting : values()) {
            if (setting.key.equals(key)) {
                return setting;
            }
        }
        return null;
    }

    boolean isSwitch() {
        return off != null;
    }

    /** What sets it to a value that {@link #wrong} has nothing against. */
    byte[] command(String value) {
        if (isSwitch()) {
            return (value.equals(ON) ? command : off).bytes();
        }
        if (this == TONES) {
            Matcher two = TWO.matcher(value);
            if (!two.matches()) {
                throw new IllegalArgumentException(value);
            }
            return command.bytes(Integer.parseInt(two.group(1)), Integer.parseInt(two.group(2)));
        }
        return command.bytes(Integer.parseInt(value));
    }

    /** The one way to write a value that {@link #wrong} has nothing against. */
    static String tidy(String value) {
        String text = value.strip().replaceAll("[\\s,/]+", " ").toUpperCase(java.util.Locale.ROOT);
        return text.matches("0+\\d+") ? String.valueOf(Integer.parseInt(text)) : text;
    }

    /** Why it can't have this value, or null when it can. */
    String wrong(String value) {
        String text = tidy(value);
        if (isSwitch()) {
            return text.equals(ON) || text.equals(OFF) ? null : "must be ON or OFF.";
        }
        if (this == TONES) {
            Matcher two = TWO.matcher(text);
            if (two.matches() && inRange(two.group(1)) && inRange(two.group(2))
                    && Math.abs(Integer.parseInt(two.group(1)) - Integer.parseInt(two.group(2))) == SHIFT) {
                return null;
            }
            return "must be " + allowed() + ", such as " + standard + ".";
        }
        return text.matches("\\d{1,3}") && inRange(text) ? null : "must be " + allowed() + ".";
    }

    private boolean inRange(String number) {
        int value = Integer.parseInt(number);
        return value >= least && value <= most;
    }

    String allowed() {
        return isSwitch() ? "ON or OFF" : this == TONES ? "two tones of " + least + " to " + most + " Hz, " + SHIFT + " Hz apart"
                : least + " to " + most;
    }
}
