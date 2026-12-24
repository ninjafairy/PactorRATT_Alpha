package com.pactorratt.alpha.modem.dragon;

/**
 * The settings the driver sets for itself. That is done at the prompt before Hostmode, where the modem shows whether it
 * took them. All go back to the modem's own values afterwards. What the user wants changed is in {@link InitFile}.
 *
 * <p>LOCK, BOX, REMOTE and HCR aren't in the manual, so they should have no function in a P4dragon. A modem that shows
 * them gets them anyway, and nothing depends on it.
 */
enum Setting {
    /** Blocks changes to the others, so it is the first to be set, and the last to go back. */
    LOCK("LOCK"),
    /** The PTC-II compatibility mode, which this driver works in. */
    COMPATIBILITY(ModemSettings.COMPATIBILITY),
    HIGHEST_LEVEL(ModemSettings.LEVEL),
    CALLSIGN("MYCALL"),
    PSK_LEVEL("PSKAMPL"),
    FSK_LEVEL("FSKAMPL"),
    /** With 1 or 3 a linked station can run commands even when {@link #REMOTE} is off. */
    DIRECT_BOX("BOX"),
    REMOTE("REMOTE"),
    /**
     * The modem's own connect text (manual, CMsg and CTExt). When someone connects, it would take the link to send it,
     * and the user would never see it.
     */
    CONNECT_TEXT("CMSG"),
    /** Would hand the link over at every empty line. */
    CHANGEOVER_ON_EMPTY_LINE("HCR"),
    /** Would hand the link over by itself. */
    AUTO_CHANGEOVER("PDUPLEX"),
    /** The program turns it on and off later, in Hostmode. */
    LISTEN("LISTEN");

    /** Its command in the modem's main menu. */
    final String command;

    Setting(String command) {
        this.command = command;
    }
}
