package com.pactorratt.alpha.modem.dxp38;

import java.io.ByteArrayOutputStream;

/**
 * Every command the driver sends, by its number in E2005. A command is a word of two bytes, {@code $80} and its own,
 * and each value or letter that belongs to it is another (2.3).
 *
 * <p>The same word means something else on its own: {@code $8000} ends a callsign and is the value 0, but as a command
 * it erases the modem's firmware while the file loader runs. So a command can only be made whole, together with what
 * has to follow it. What must never be sent isn't here: a reset ({@code $8008}, {@code $8009}), the file loader
 * ({@code $8000}, {@code $8001}, {@code $800F}), writing to the modem's memory ({@code $8096}, and the receive gain,
 * {@code $806C}, which it keeps for good), and anything that
 * transmits and isn't P-MODE.
 */
enum Command {

    /** Works even when the firmware is damaged (2.7). */
    UNIT_STATUS(0x02, Follows.NOTHING),
    /** Ends a call, a link or FEC at once. The other station isn't told. */
    ABORT(0x06, Follows.NOTHING),
    /** Ends a link or FEC once the text in front of it has gone out. */
    DISCONNECT(0x07, Follows.NOTHING),
    /** Hands the link over once the text in front of it has gone out. Ignored while the other end is sending. */
    OVER(0x0C, Follows.NOTHING),
    MYCALL(0x13, Follows.CALLSIGN),
    CALL(0x19, Follows.CALLSIGN),
    CALL_LONG_PATH(0x1A, Follows.CALLSIGN),
    FEC(0x1C, Follows.END),
    CONNECT_ENABLE_OFF(0x42, Follows.NOTHING),
    CONNECT_ENABLE_ON(0x52, Follows.NOTHING),
    LISTEN_OFF(0x48, Follows.NOTHING),
    LISTEN_ON(0x58, Follows.NOTHING),
    ECHO_OFF(0x49, Follows.NOTHING),
    OFFSET_REPORTS_OFF(0x4D, Follows.NOTHING),
    CLEAR_ON_DISCONNECT_ON(0x57, Follows.NOTHING),
    LOD_VERSION(0x76, Follows.NOTHING),
    S28_VERSION(0x77, Follows.NOTHING),
    BOOT_VERSION(0x78, Follows.NOTHING),
    PRODUCT(0x7B, Follows.NOTHING),
    LIGHTS(0x7D, Follows.NOTHING),
    STANDBY(0x83, Follows.NOTHING),
    FSK_MODES(0x84, Follows.NOTHING),
    /** Takes the link while the other end is sending, and is ignored otherwise. */
    FORCED_OVER(0x87, Follows.NOTHING),
    /** Ends the link while the other end is sending, and is ignored otherwise. */
    FORCED_END(0x88, Follows.NOTHING),
    HARDWARE(0xA0, Follows.NOTHING),
    WRU_OFF(0xC2, Follows.NOTHING),
    PTT_OFF(0xCA, Follows.NOTHING),
    PTT_ON(0xDA, Follows.NOTHING),
    /** Then {@code +?} in a text is only text. */
    OVER_IN_TEXT_OFF(0xCC, Follows.NOTHING),
    OVER_IN_TEXT_ON(0xDC, Follows.NOTHING),
    NORMAL_TONES_OFF(0x4B, Follows.NOTHING),
    NORMAL_TONES_ON(0x5B, Follows.NOTHING),
    HUFFMAN_OFF(0xC9, Follows.NOTHING),
    HUFFMAN_ON(0xD9, Follows.NOTHING),
    FSK_OUTPUT_OFF(0xCB, Follows.NOTHING),
    FSK_OUTPUT_ON(0xDB, Follows.NOTHING),
    CONTROL_DELAY(0xE0, Follows.VALUE),
    TRANSMIT_DELAY(0xE1, Follows.VALUE),
    AUDIO_DELAY(0xE2, Follows.VALUE),
    FILTER(0xEB, Follows.VALUE),
    TONES(0xEC, Follows.TONES),
    CROSS_CODE(0xEE, Follows.VALUE),
    SPEED(0xF0, Follows.VALUE),
    CS_DELAY(0xF1, Follows.VALUE),
    MAX_UP(0xF2, Follows.VALUE),
    MAX_TRY(0xF3, Follows.VALUE),
    MAX_DOWN(0xF4, Follows.VALUE),
    MAX_ERRORS(0xF5, Follows.VALUE),
    FEC_SPEED(0xF6, Follows.VALUE),
    FEC_REPEATS(0xF7, Follows.VALUE),
    MEMORY_ARQ(0xF8, Follows.VALUE);

    private enum Follows { NOTHING, VALUE, TONES, CALLSIGN, END }

    static final int WORD = 0x80;
    private static final int END = 0x00;

    /** The second byte of its word. */
    final int code;
    private final Follows follows;

    Command(int code, Follows follows) {
        this.code = code;
        this.follows = follows;
    }

    /** One that needs nothing else. */
    byte[] bytes() {
        return switch (follows) {
            case NOTHING -> words("");
            case END -> words(String.valueOf((char) END));
            default -> throw incomplete();
        };
    }

    byte[] bytes(int value) {
        if (follows != Follows.VALUE || value < 0 || value > 0xFF) {
            throw incomplete();
        }
        return words(String.valueOf((char) value));
    }

    /** In Hz. Each is two words, the high byte first. */
    byte[] bytes(int mark, int space) {
        if (follows != Follows.TONES || Math.min(mark, space) < 300 || Math.max(mark, space) > 3_000) {
            throw incomplete();
        }
        return words("" + (char) (mark >> 8) + (char) (mark & 0xFF) + (char) (space >> 8) + (char) (space & 0xFF));
    }

    byte[] bytes(String callsign) {
        if (follows != Follows.CALLSIGN || callsign.isEmpty()) {
            throw incomplete();
        }
        return words(callsign + (char) END);
    }

    private IllegalArgumentException incomplete() {
        return new IllegalArgumentException(this + " can't be sent like that");
    }

    private byte[] words(String with) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(WORD);
        out.write(code);
        for (char c : with.toCharArray()) {
            out.write(WORD);
            out.write(c);
        }
        return out.toByteArray();
    }

    /** As HAL's document writes it, such as {@code $801A}. */
    @Override
    public String toString() {
        return shown(code);
    }

    static String shown(int code) {
        return String.format("$80%02X", code);
    }
}
