package com.pactorratt.alpha.modem.dxp38;

import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * Puts the modem's bytes together into reports, however they arrive (2.3): {@code $80} starts a word, {@code $81} says
 * that the next byte is text whatever it is, and everything else is text.
 *
 * <p>Several words belong together, and how many depends on the first (3.5, 3.6). Read as words of their own they
 * would mean something else: in a callsign, {@code $8030} is a zero, and not "received text follows".
 *
 * <p>The modem confirms a command by repeating it. By the examples (4.7) that is the first word alone, but section 3
 * also speaks of "additional status bytes". So when the value or callsign that was sent follows the confirmation, it
 * belongs to that. As words of their own, {@code $80EB $8002} would leave a unit status that waits for its value, and
 * the 1 in a callsign ({@code $8031}) would turn the next text into this end's own. Only the whole of it counts: words
 * that match in part and then don't are read again, as reports.
 *
 * <p>When a byte was lost, it gives up as little as it can. The next report is read right again in any case.
 */
final class ReportReader {

    private static final int LITERAL = 0x81;
    private static final int NONE = -1;
    private static final int LONGEST_CALLSIGN = 8;
    private static final int LONGEST_SERIAL_NUMBER = 22;

    /** The first half of a word, until the second comes. */
    private int half;
    /** The report that is still missing something, or {@link #NONE}. */
    private int code = NONE;
    private int missing;
    /** It is a callsign, so it can be complete before that. */
    private boolean open;
    private final StringBuilder with = new StringBuilder();

    private final StringBuilder text = new StringBuilder();
    private boolean ownText;

    private final IntFunction<String> sentWith;
    /** What may follow the last confirmation, and how much of it has. */
    private String repeat = "";
    private int repeated;

    /**
     * @param sentWith the second byte of each word that was sent behind the command with this number, while that waits
     *                 for its confirmation; empty for none
     */
    ReportReader(IntFunction<String> sentWith) {
        this.sentWith = sentWith;
    }

    void read(byte[] bytes, int length, Consumer<Report> to) {
        for (int i = 0; i < length; i++) {
            feed(bytes[i] & 0xFF, to);
        }
        endText(to);
    }

    /** Nothing has come for so long that what is missing never will. */
    void giveUp(Consumer<Report> to) {
        half = 0;
        endRepeat(to);
        if (code != NONE && open) {
            finish(to);
        }
        code = NONE;
    }

    /** False in the middle of a report or a word. */
    boolean idle() {
        return code == NONE && half == 0;
    }

    private void feed(int b, Consumer<Report> to) {
        if (half == LITERAL) {
            half = 0;
            character(b, to);
        } else if (half == Command.WORD) {
            if (b == Command.WORD && (code == NONE || open)) {
                // No report starts with $8080, and no callsign has it. One byte was lost, and this is the next word.
                return;
            }
            half = 0;
            word(b, to);
        } else if (b == Command.WORD || b == LITERAL) {
            half = b;
        } else if (code != NONE && (!open || b == Report.END || isInCallsign(b))) {
            // Text never comes in the middle of a report, so this lost its $80.
            word(b, to);
        } else {
            character(b, to);
        }
    }

    private void character(int b, Consumer<Report> to) {
        endRepeat(to);
        if (code != NONE) {
            finish(to);
        }
        text.append((char) b);
    }

    /** What has come of it is the whole, or it wasn't a repetition. The end of a callsign may be missing. */
    private void endRepeat(Consumer<Report> to) {
        String came = repeat.substring(0, repeated);
        boolean whole = repeat.equals(came) || repeat.equals(came + (char) Report.END);
        repeat = "";
        repeated = 0;
        if (!whole) {
            came.chars().forEach(b -> word(b, to));
        }
    }

    private void word(int b, Consumer<Report> to) {
        if (repeated < repeat.length()) {
            if (b == repeat.charAt(repeated)) {
                repeated++;
                to.accept(new Report(Report.END, ""));
                return;
            }
            endRepeat(to);
        }
        if (code != NONE) {
            if (!open || isInCallsign(b)) {
                with.append((char) b);
                if (--missing == 0) {
                    finish(to);
                }
                return;
            }
            finish(to);
            if (b == Report.END) {
                return;
            }
        }
        endText(to);
        code = b;
        with.setLength(0);
        int most = belonging(b);
        open = most < 0;
        missing = Math.abs(most);
        if (missing == 0) {
            finish(to);
        }
    }

    /** How many words follow. Less than 0 when they end with {@code $8000}: then it is the most there can be. */
    private static int belonging(int code) {
        return switch (code) {
            case 0x02, 0x27, 0x2D, 0x2E, 0x71, 0x73, 0x74, Report.STATUS, 0x7D, 0x7E, 0xA3 -> 1;
            case 0x76, 0x77, 0x78, 0x79, 0x7B, 0x7C, Report.REFUSED, 0xA0, 0xA1, 0xA2 -> 2;
            case 0x75 -> 4;
            case 0x70 -> 8;
            case 0x72 -> 14;
            case 0x20, 0x21, 0x22, 0x26, 0x28, 0x2A, Report.LINKED, 0x2C -> -LONGEST_CALLSIGN;
            case 0xA4 -> -LONGEST_SERIAL_NUMBER;
            default -> 0;
        };
    }

    /** The modem makes callsigns upper case (3.2). */
    private static boolean isInCallsign(int b) {
        return b >= 0x20 && b <= 0x5F;
    }

    private void finish(Consumer<Report> to) {
        Report whole = new Report(code, with.toString());
        code = NONE;
        switch (whole.code()) {
            case Report.RECEIVED_FOLLOWS -> ownText = false;
            case Report.SENT_FOLLOWS, Report.SECOND_PORT_FOLLOWS -> ownText = true;
            // From here on only the other station can send. If the switch back is missing, its text isn't lost.
            case Report.LINKED -> ownText = false;
            case Report.STATUS -> ownText &= switch (whole.value(0)) {
                case Report.STANDBY, Report.STANDBY_LISTENING, Report.RECEIVING_END -> false;
                default -> true;
            };
            default -> {
            }
        }
        if (whole.with().isEmpty()) {
            // Asked now, because the command is over once this is told.
            repeat = sentWith.apply(whole.code());
            repeated = 0;
        }
        to.accept(whole);
    }

    private void endText(Consumer<Report> to) {
        if (!text.isEmpty()) {
            Report whole = new Report(ownText ? Report.OWN_TEXT : Report.TEXT, text.toString());
            text.setLength(0);
            to.accept(whole);
        }
    }
}
