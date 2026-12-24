package com.pactorratt.alpha.modem.dxp38;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a user types in the Debug Monitor, as the hex words of HAL's document: {@code 80A0}, or {@code 80F6 8001} with
 * a value.
 *
 * <p>Only what is known to do no harm gets through, and only whole. If the end of a command were missing, the modem
 * would take the next one from the driver for it.
 */
final class TypedCommand {

    private static final Pattern WORD = Pattern.compile("\\$?80([0-9A-F]{2})");
    /** A callsign, which ends with {@code $8000}. */
    private static final int CALLSIGN = -1;
    private static final int LONGEST_CALLSIGN = 8;

    private TypedCommand() {
    }

    /**
     * @param running false until the modem has said that its firmware runs. In its file loader, {@code $8000} would
     *                erase that, so nothing longer than one word may go out before.
     * @return one for each command, to be sent as they are
     * @throws IOException with what is wrong, for the user
     */
    static List<byte[]> read(String typed, boolean running) throws IOException {
        String[] words = typed.strip().toUpperCase(Locale.ROOT).split("[\\s,]+");
        List<byte[]> commands = new ArrayList<>();
        for (int at = 0; at < words.length; ) {
            int code = half(words[at]);
            int belonging = belonging(code);
            if (belonging != 0 && !running) {
                throw new IOException("The DXP38 hasn't answered yet, so only commands of one word can be sent.");
            }
            int end = at + 1 + (belonging == CALLSIGN ? callsign(words, at + 1) : belonging);
            if (end > words.length) {
                throw new IOException(Command.shown(code) + " isn't complete. " + belonging + " more has to follow.");
            }
            ByteArrayOutputStream command = new ByteArrayOutputStream();
            for (; at < end; at++) {
                command.write(Command.WORD);
                command.write(half(words[at]));
            }
            commands.add(command.toByteArray());
        }
        return commands;
    }

    private static int half(String word) throws IOException {
        Matcher found = WORD.matcher(word);
        if (!found.matches()) {
            throw new IOException("Type commands as in HAL's document E2005, such as 80A0.\n"
                    + "A value follows as a word of its own: 80F6 8001.");
        }
        return Integer.parseInt(found.group(1), 16);
    }

    /** @return how many words the callsign has with its end */
    private static int callsign(String[] words, int from) throws IOException {
        for (int length = 0; from + length < words.length && length <= LONGEST_CALLSIGN; length++) {
            int letter = half(words[from + length]);
            if (letter == Report.END && length > 0) {
                return length + 1;
            }
            if (letter < 0x20 || letter > 0x5F) {
                break;
            }
        }
        throw new IOException("A callsign is 1 to 8 letters, each a word such as 8041, and then 8000.");
    }

    /** @return how many words have to follow, or {@link #CALLSIGN} */
    private static int belonging(int code) throws IOException {
        return switch (code) {
            // Questions, and what the program's buttons send too.
            case 0x02, 0x05, 0x06, 0x07, 0x0C, 0x83, 0x87, 0x88 -> 0;
            case 0x70, 0x71, 0x72, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78, 0x79, 0x7B, 0x7C, 0x7D, 0x7E -> 0;
            case 0xA0, 0xA1, 0xA2, 0xA3, 0xA4 -> 0;
            // Settings that are gone when it is switched off.
            case 0x40, 0x41, 0x42, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4A, 0x4B, 0x4C, 0x4D, 0x4E -> 0;
            case 0x50, 0x51, 0x52, 0x54, 0x56, 0x57, 0x58, 0x59, 0x5A, 0x5B, 0x5C, 0x5D, 0x5E -> 0;
            case 0xC0, 0xC1, 0xC2, 0xC3, 0xC4, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCC, 0xCD -> 0;
            case 0xD0, 0xD1, 0xD2, 0xD3, 0xD4, 0xD5, 0xD6, 0xD7, 0xD9, 0xDA, 0xDB, 0xDC, 0xDD -> 0;
            case 0xE0, 0xE1, 0xE2, 0xE3, 0xE4, 0xE5, 0xE6, 0xE7, 0xE8, 0xE9, 0xEB, 0xED, 0xEE -> 1;
            case 0xF0, 0xF1, 0xF2, 0xF3, 0xF4, 0xF5, 0xF6, 0xF7, 0xF8 -> 1;
            case 0x13 -> CALLSIGN;
            case 0x00, 0x01, 0x0F, 0x6C, 0x96 -> throw refused(code, "it changes what the modem keeps for good.");
            case 0x03, 0x08, 0x09 -> throw refused(code, "it can reset the modem.");
            case 0x33, 0x34, 0x69, 0x6A, 0x6B, 0x6D, 0x6F ->
                    throw refused(code, "PactorRATT couldn't reach the modem after it.");
            // At a modem that refuses it at once, its values could act as commands, and $8008 is a reset.
            case 0xEC -> throw refused(code, "the driver sets the tones for P-MODE itself.");
            case 0x19, 0x1A, 0x1C -> throw refused(code, "use the buttons for calls and FEC.");
            default -> throw refused(code, "it isn't for P-MODE.");
        };
    }

    private static IOException refused(int code, String why) {
        return new IOException(Command.shown(code) + " can't be sent from here: " + why);
    }
}
