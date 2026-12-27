package com.pactorratt.alpha.modem.dragon;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.LinkState.Speed;

/**
 * What the status channel says (manual, STatus, and Status output in hostmode).
 *
 * @param mode     bits 4 to 6 of the first byte
 * @param sending  this end is transmitting, or would be
 * @param activity bits 0 to 2
 * @param level    the link's Pactor level, or 0 without a link
 * @param speed    the speed within that level, from 0
 */
record Status(int mode, boolean sending, int activity, int level, int speed) {

    private static final int PACTOR_ARQ = 2;
    private static final int PACTOR_FEC = 4;
    private static final String[] MODES = {"standby", "AMTOR ARQ", "Pactor ARQ", "AMTOR FEC", "Pactor FEC",
            "RTTY or CW", "listen", "standby, channel busy"};

    /** For Pactor-III only the raw rate of each speed level, which is good enough to show how fast it is. */
    private static final int[] LEVEL_3_BITS = {200, 600, 1400, 2800, 3200, 3600};
    /** The same for Pactor-4, about, as Winlink's program shows them. */
    private static final int[] LEVEL_4_BITS = {47, 85, 150, 300, 450, 1100, 2200, 3300, 4400, 5500};

    /** The level byte only goes to 4. What its other bits would mean isn't in the manual. */
    private static final int LEVEL_BITS = 7;

    static Status of(byte[] data) {
        int first = data.length > 0 ? data[0] & 0xFF : 0;
        return new Status(first >> 4 & 7, (first & 8) != 0, first & 7,
                data.length > 1 ? data[1] & LEVEL_BITS : 0, data.length > 2 ? data[2] & 0xFF : 0);
    }

    /**
     * Calling a station that hasn't answered yet. A real PTC-II and PTC-IIe show that as standby with only the sending
     * bit set ({@code 8F}). The manual doesn't mention it. A P4dragon that says Pactor ARQ then is understood too.
     */
    private boolean calling() {
        return mode == 0 && sending;
    }

    /** On the air, or trying to be: calling, linked or sending FEC, in any mode. */
    boolean busy() {
        return calling() || mode >= 1 && mode <= 5;
    }

    /** @param fec what is being sent, because the modem doesn't say; or null */
    LinkState state(Fec fec) {
        if (calling()) {
            return new LinkState(Mode.ARQ, "calling", null, Activity.PHASING, null);
        }
        Mode now = switch (mode) {
            // Channel busy is standby too: another station was heard.
            case 0, 7 -> Mode.STANDBY;
            case PACTOR_ARQ -> Mode.ARQ;
            case PACTOR_FEC -> Mode.FEC;
            case 6 -> Mode.LISTEN;
            default -> Mode.OTHER;
        };
        Activity does = switch (activity) {
            case 0 -> Activity.ERROR;
            case 1 -> Activity.REQUEST;
            case 2 -> Activity.TRAFFIC;
            case 3 -> Activity.IDLE;
            case 4 -> Activity.CHANGEOVER;
            case 5 -> Activity.PHASING;
            case 6 -> Activity.SYNC;
            // 7, "ignore": nothing is defined for it. While it listens, that means a quiet channel.
            default -> now == Mode.LISTEN ? Activity.LISTENING : Activity.STANDBY;
        };
        return new LinkState(now, MODES[mode], now != Mode.ARQ ? null : sending ? Role.ISS : Role.IRS, does,
                now == Mode.ARQ ? speed(level, speed)
                        : now == Mode.FEC && fec != null ? speed(fec.level(), index(fec)) : null);
    }

    private static int index(Fec fec) {
        return fec.level() >= 3 ? fec.speed() - 1 : Integer.numberOfTrailingZeros(fec.speed() / 100);
    }

    /**
     * Null when the level isn't known yet, or isn't one of these. For Pactor-4 the manual says 0 to 10, though it has
     * only 10 speed levels. The other levels count from 0, so this takes that for Pactor-4 too, and 10 for the highest.
     */
    private static Speed speed(int level, int index) {
        return switch (level) {
            case 1, 2 -> index > 3 ? null : new Speed("P-" + "I".repeat(level) + " " + (100 << index), 100 << index);
            case 3 -> index >= LEVEL_3_BITS.length ? null : new Speed("P-III SL" + (index + 1), LEVEL_3_BITS[index]);
            case 4 -> {
                int shown = Math.min(index, LEVEL_4_BITS.length - 1);
                yield new Speed("P-4 SL" + (shown + 1), LEVEL_4_BITS[shown]);
            }
            default -> null;
        };
    }
}
