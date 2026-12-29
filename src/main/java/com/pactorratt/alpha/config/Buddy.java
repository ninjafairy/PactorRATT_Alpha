package com.pactorratt.alpha.config;

/**
 * One buddies-file entry. {@link #callsign()} is the identity used by Connect.
 * {@link #listLabel()} is the Stations-tree text.
 */
public final class Buddy {

    public static final int NAME_MAX = 40;
    public static final int NOTE_MAX = 200;
    /** Callsign column in the Stations tree. Names start at the next column. */
    public static final int LABEL_CALL_COLUMNS = 12;

    private final String callsign;
    private final String name;
    private final String note;

    public Buddy(String callsign, String name, String note) {
        this.callsign = callsign == null ? "" : callsign;
        this.name = name == null ? "" : name;
        this.note = note == null ? "" : note;
    }

    public String callsign() {
        return callsign;
    }

    public String name() {
        return name;
    }

    public String note() {
        return note;
    }

    /**
     * Callsign padded to {@link #LABEL_CALL_COLUMNS}, then the name in a column of {@code nameWidth}, then the note.
     * Longer callsigns are cut on this label only, and longer names end in an ellipsis.
     *
     * @param columns how many characters there is room for. The label is cut to that, with an ellipsis
     */
    public String listLabel(int nameWidth, int columns) {
        String shown = callsign.length() > LABEL_CALL_COLUMNS
                ? callsign.substring(0, LABEL_CALL_COLUMNS)
                : callsign;
        // One more, so that a full column doesn't touch the note.
        String label = padded(shown, LABEL_CALL_COLUMNS) + padded(cut(name, nameWidth), nameWidth + 1) + note;
        return cut(label.stripTrailing(), columns);
    }

    private static String padded(String text, int width) {
        return text + " ".repeat(Math.max(0, width - text.length()));
    }

    /** At most this many characters, the last one an ellipsis when some are missing. */
    private static String cut(String text, int width) {
        return text.length() <= width ? text : text.substring(0, Math.max(0, width - 1)).stripTrailing() + "\u2026";
    }

    /** Full callsign, name and note for the hover tip. */
    public String tooltip() {
        String first = name.isEmpty() ? callsign : callsign + " " + name;
        return note.isEmpty() ? first : "<html><div style='width:300px'>" + escaped(first) + "<br>" + escaped(note)
                + "</div></html>";
    }

    private static String escaped(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Null when {@code raw} can be stored. Blank is allowed. */
    public static String nameError(String raw) {
        return error("Name", raw, NAME_MAX);
    }

    /** The same for a note. */
    public static String noteError(String raw) {
        return error("Note", raw, NOTE_MAX);
    }

    private static String error(String what, String raw, int most) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        if (raw.indexOf('|') >= 0) {
            return what + " cannot contain |.";
        }
        if (raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0) {
            return what + " cannot contain a line break.";
        }
        if (raw.trim().length() > most) {
            return what + " is limited to " + most + " characters.";
        }
        return null;
    }

    @Override
    public String toString() {
        return callsign;
    }
}
