package com.pactorratt.alpha.modem.ptc2ex;

/**
 * The settings PactorRATT needs in a certain way while it is connected, in the order to set them. That is done at the
 * modem's prompt, and the modem gets its own values back there. What the user wants changed is in {@link InitFile}.
 */
enum Setting {
    /** First, because it blocks changes to the others. */
    LOCK("LOCK"),
    /** Before the rest, so that nothing it hears gets into the answers. In Hostmode, {@code %L} turns it on and off. */
    LISTEN("LISTEN"),
    CALLSIGN("MYCALL"),
    HIGHEST_LEVEL("MYLEVEL"),
    PSK_LEVEL("PSKAMPL"),
    FSK_LEVEL("FSKAMPL"),
    /** With 1 or 3 a linked station can run commands even when {@link #REMOTE} is off. */
    DIRECT_BOX("BOX"),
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
    /**
     * With 2 the modem says when its status has changed, so that it needn't be asked all the time (manual, 6.91 and
     * 10.6.1). Last, because at the prompt it says so in the middle of anything.
     */
    STATUS_NEWS("STATUS");

    /** Its command in the modem's main menu. */
    final String command;

    Setting(String command) {
        this.command = command;
    }
}
