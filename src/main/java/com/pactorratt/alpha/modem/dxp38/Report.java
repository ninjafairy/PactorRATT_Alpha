package com.pactorratt.alpha.modem.dxp38;

/**
 * One thing the modem said: the answer to a command, news of its own, or text.
 *
 * @param code the second byte of its word, such as 0x2B for {@code $802B}, or {@link #TEXT} or {@link #OWN_TEXT}
 * @param with the second byte of each word that belongs to it, one a character; for text, the text
 */
record Report(int code, String with) {

    /** From the other station, or heard while listening. */
    static final int TEXT = 0x100;
    /** The modem's copy of what this end sends. */
    static final int OWN_TEXT = 0x101;

    /** Nothing new: the end of a report that is complete without it, or a word that repeats what was sent. */
    static final int END = 0x00;
    static final int RESET = 0x09;
    static final int DISCONNECTED = 0x23;
    static final int LINK_FAILED = 0x24;
    static final int LINKED = 0x2B;
    /** Text after this is what was received. */
    static final int RECEIVED_FOLLOWS = 0x30;
    /** Text after this is what this end sends. */
    static final int SENT_FOLLOWS = 0x31;
    /** Text after this comes from another port, which the DXP38 doesn't have. */
    static final int SECOND_PORT_FOLLOWS = 0x32;
    static final int STATUS = 0x7A;
    static final int REFUSED = 0x7F;

    /** What {@link #STATUS} says when the modem is back in standby, or receiving on a link. */
    static final int STANDBY_LISTENING = 0x0C;
    static final int STANDBY = 0x0D;
    static final int RECEIVING_END = 0x0F;

    int value(int at) {
        return with.charAt(at);
    }
}
