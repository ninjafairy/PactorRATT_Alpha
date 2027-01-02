package com.pactorratt.alpha.modem.ptc2usb;

import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * Sees a changeover through. The modem keeps its {@code %Q} in its buffer, behind the text, until all of that is confirmed.
 * When both stations act at nearly the same moment, that can go wrong in two ways. Both happened on a PTC-II and a PTC-IIe
 * on 2026-12-30:
 * <ul>
 * <li>The other station takes the link before the {@code %Q} had its turn. It stays in the buffer then, and hands the link
 * straight back the next time this end gets it. So it is taken out, but only when no text is left with it.
 * <li>The other station's modem has such a one left, and hands the link back within the same exchange. This end never shows
 * that it was receiving, so the program would wait for the link for ever. So it is handed over once more.
 * </ul>
 * The modem tells what is left: {@code L} how many items wait in its buffer, not counting what is on its way, and {@code %T}
 * how many characters are confirmed in this link. Only used by who holds the driver's action lock.
 */
final class Changeover {

    /** How often the modem is asked while a changeover isn't through. */
    private static final long LOOK_MS = 1_000;
    /** How long nothing may happen before it counts as given back. On a cable a normal one took up to 3.5 s. */
    static final long GIVEN_BACK_MS = 10_000;
    private static final int TRIES = 2;
    private static final long UNKNOWN = -1;

    private final HostLink host;
    private final int channel;
    private final LinkTracker tracker;
    private final BooleanSupplier sendsByItself;
    private final DebugLog debugLog;

    private boolean waiting;
    /** What was unsent has been thrown away, so nothing is lost with the changeover. */
    private boolean dumped;
    /** The modem has been given text that {@link #confirmed} doesn't tell about. */
    private boolean text;
    /** What {@code %T} shows once all the text is confirmed, if that is known. */
    private long confirmed = UNKNOWN;
    /** The same, before the text that is just being given to it. */
    private long start = UNKNOWN;
    private boolean receiving;
    /** The other station took the link while there was something left, which stayed in the modem. */
    private boolean held;
    private long looked;
    private long quietSince;
    private long quietAt = UNKNOWN;
    private int tries;

    /** @param sendsByItself whether the modem may put text of its own into a link. That isn't counted here. */
    Changeover(HostLink host, int channel, LinkTracker tracker, BooleanSupplier sendsByItself, DebugLog debugLog) {
        this.host = host;
        this.channel = channel;
        this.tracker = tracker;
        this.sendsByItself = sendsByItself;
        this.debugLog = debugLog;
    }

    /** Before text goes to the modem in a link. */
    void beforeText() throws IOException, InterruptedException {
        start = confirmed;
        if (start == UNKNOWN && !text) {
            long now = confirmed();
            // The callsign of the station that called counts, but only some seconds after the link is up.
            if (now > 0 || !tracker.weCalled()) {
                start = now;
            }
        }
        // Until the modem has all of it.
        confirmed = UNKNOWN;
        text = true;
        dumped = false;
    }

    /** The modem has taken all of it. */
    void textGiven(int characters) {
        confirmed = start == UNKNOWN ? UNKNOWN : start + characters;
    }

    /** The modem has taken a {@code %Q}. @param dumped after a {@code %C} */
    void asked(boolean dumped) {
        waiting = true;
        this.dumped = dumped;
        if (dumped) {
            // Some of it can still be on its way.
            confirmed = UNKNOWN;
            text = true;
        }
        tries = 0;
        looked = 0;
        quietAt = UNKNOWN;
    }

    /** Something else was sent to the modem, such as a disconnect. What is left there isn't only a changeover then. */
    void forget() {
        waiting = false;
        confirmed = UNKNOWN;
        text = true;
    }

    /** With each status. */
    void look(LinkState state) throws IOException, InterruptedException {
        if (state.mode() != Mode.ARQ || !tracker.linked()) {
            waiting = false;
            text = false;
            confirmed = UNKNOWN;
            receiving = false;
            held = false;
            return;
        }
        boolean turned = receiving != (state.role() == Role.IRS);
        receiving = state.role() == Role.IRS;
        held &= receiving;
        long now = System.nanoTime() / 1_000_000;
        if (!waiting || !turned && now - looked < LOOK_MS) {
            return;
        }
        looked = now;
        int left = left();
        if (left < 0) {
            waiting = false;
        } else if (receiving) {
            takeOut(left);
        } else {
            handOverAgain(left, state.activity(), now);
        }
    }

    private void takeOut(int left) throws IOException, InterruptedException {
        if (left == 0) {
            waiting = false;
            if (!held) {
                // It had its turn, so all the text before it is confirmed.
                confirmed = confirmed();
                text = false;
            }
            // Otherwise its turn is only beginning. The buffer is empty before the status shows that, and the text is still
            // on its way, so what is confirmed now isn't all of it.
        } else if (left == 1 && !sendsByItself.getAsBoolean()
                && (dumped || !text || confirmed != UNKNOWN && confirmed == confirmed())) {
            debugLog.info("The other station took the link before it was handed over. That is taken out of the modem's buffer,"
                    + " or it would hand the link back the next time");
            host.command(channel, "%C");
            waiting = false;
        } else {
            // There is text left. It goes out at the next turn, and the changeover after it.
            held = true;
        }
    }

    private void handOverAgain(int left, Activity does, long now) throws IOException, InterruptedException {
        long sent = left > 0 || does != Activity.IDLE ? UNKNOWN : confirmed();
        if (sent == UNKNOWN || sent != quietAt || !dumped && sent < confirmed) {
            quietAt = sent;
            quietSince = now;
        } else if (now - quietSince >= GIVEN_BACK_MS) {
            quietAt = UNKNOWN;
            if (tries++ < TRIES) {
                debugLog.info("The other station's modem handed the link straight back. Handing it over once more");
                host.command(channel, "%Q");
            } else {
                debugLog.info("The other station's modem hands the link back each time");
                waiting = false;
                tracker.handedBack();
            }
        }
    }

    // ---- what the modem says

    /** @return how many items wait in the modem's buffer, or -1 when it doesn't say */
    private int left() throws IOException, InterruptedException {
        // Such as "0 0 1 0 0 4": messages and packets for the PC, items not sent, not confirmed, tries, state.
        String[] part = host.question(channel, "L").strip().split("\\s+");
        return part.length == 6 && part[2].matches("\\d{1,6}") ? Integer.parseInt(part[2]) : -1;
    }

    private long confirmed() throws IOException, InterruptedException {
        String count = host.question(channel, "%T").strip();
        return count.matches("\\d{1,15}") ? Long.parseLong(count) : UNKNOWN;
    }
}
