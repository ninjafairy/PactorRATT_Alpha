package com.pactorratt.alpha.ui;

import java.awt.Color;

/** Simple AIM-era inspired palette for Phase 1 shell. */
public final class UiColors {
    public static final Color PANEL_BG = new Color(0xD4, 0xD0, 0xC8);
    public static final Color WINDOW_BG = new Color(0xC0, 0xC0, 0xC0);
    public static final Color TRANSCRIPT_BG = Color.WHITE;
    public static final Color REMOTE_TEXT = Color.BLACK;
    public static final Color LOCAL_PENDING = Color.GRAY;
    public static final Color LOCAL_CONFIRMED = new Color(0x00, 0x80, 0x00);
    public static final Color TNC_CONNECTED = new Color(0x00, 0xA0, 0x00);
    public static final Color TNC_OFFLINE = Color.RED;
    public static final Color TNC_OFFLINE_DIM = new Color(0x66, 0x00, 0x00);
    /** "XMIT Inhibit" in the status row. Darker than {@link #LINK_RQ} so bold text reads on {@link #PANEL_BG}. */
    public static final Color TNC_XMIT_INHIBIT = new Color(0xE0, 0x6C, 0x00);
    public static final Color LINK_PHASING = new Color(0x4F, 0xC3, 0xF7);
    public static final Color LINK_CHO = new Color(0xFF, 0xEE, 0x58);
    public static final Color LINK_IDLE = new Color(0x8E, 0xCA, 0xE6);
    public static final Color LINK_TRAFFIC = new Color(0x66, 0xBB, 0x6A);
    public static final Color LINK_ERROR = new Color(0xFF, 0x6B, 0x6B);
    public static final Color LINK_RQ = new Color(0xFF, 0xA7, 0x26);
    /** What can go wrong with a setting, and one the user has changed all the same. Text on white or grey. */
    public static final Color RISK = new Color(0xA8, 0x4A, 0x00);

    /** Around texts and lists, and between the parts of a status row. */
    public static final Color LINE = new Color(0xA0, 0xA0, 0xA0);
    /** Between the cells of a table. */
    public static final Color GRID = new Color(0xE2, 0xE2, 0xE2);
    /** Behind a setting that is new. */
    public static final Color NEW_SETTING = new Color(0xC6, 0xF0, 0xBC);

    private UiColors() {
    }
}
