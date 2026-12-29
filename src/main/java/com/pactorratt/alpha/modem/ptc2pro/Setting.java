package com.pactorratt.alpha.modem.ptc2pro;

/**
 * The settings the driver sets for itself, in Hostmode, in the order to change them. All get the modem's own values
 * back at its prompt afterwards. What the user wants changed is in {@link InitFile}, and is set before Hostmode.
 */
enum Setting {
    /** First, because it blocks changes to the others, and Hostmode doesn't say so. */
    LOCK("LOCK"),
    CALLSIGN("MYCALL"),
    HIGHEST_LEVEL("MYLEVEL"),
    PSK_LEVEL("PSKAMPL"),
    FSK_LEVEL("FSKAMPL"),
    /** With 1 or 3 a linked station can run commands even when {@link #REMOTE} is off. */
    DIRECT_BOX("BOX"),
    /** With 2 a linked station can even tune the radio (manual, 6.82). */
    REMOTE("REMOTE"),
    /**
     * The modem's own connect text (manual, 6.21 and 6.25). When someone connects, it would take the link to send
     * it, and the user would never see it.
     */
    CONNECT_TEXT("CMSG"),
    /** Would hand the link over at every empty line. */
    CHANGEOVER_ON_EMPTY_LINE("HCR"),
    /** Would hand the link over by itself. */
    AUTO_CHANGEOVER("PDUPLEX"),
    LISTEN("LISTEN"),
    /**
     * With 2 the modem says when its status has changed, so that it needn't be asked all the time (manual,
     * 6.92 and 10.6.1).
     */
    STATUS_NEWS("STATUS");

    /** Its command in the modem's main menu. */
    final String command;

    Setting(String command) {
        this.command = command;
    }

    /**
     * What sets it in Hostmode. Those with {@code #} are main menu commands, and always seem to work. That way to send
     * them isn't in the manual.
     */
    String set(String value) {
        return switch (this) {
            case CALLSIGN -> "I " + value;
            // Only 0 or 1. The main menu command also has 5.
            case LISTEN -> "%L " + value;
            default -> "#" + command + " " + value;
        };
    }
}
