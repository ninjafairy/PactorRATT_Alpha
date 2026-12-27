package com.pactorratt.alpha.onair;

import javax.swing.Timer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Decides when an on-air report goes out: every 5 minutes, and 5 seconds after the last of a run of changes. A CQ goes
 * out at once. The rules are in {@code docs/On_Air_Reports_Plan.md}.
 *
 * <p>Everything here is on the event thread. The program tells it that something has changed, never what. What the
 * station is doing is asked for when a report goes out, so that it always has the newest of everything.
 */
public final class OnAirReporter {

    static final long SETTLE_MS = 5_000;
    static final long EVERY_MS = 5 * 60_000;
    /** A CQ can be over in seconds, and then nobody who looks at the list would see it. */
    static final long CQ_MS = 5 * 60_000;

    /** A clock, and what runs later on the event thread. */
    interface Timers {
        long nowMs();

        /** Runs it once. @return what keeps it from running */
        Runnable after(long ms, Runnable what);
    }

    private static final Timers SWING = new Timers() {
        @Override
        public long nowMs() {
            return System.nanoTime() / 1_000_000;
        }

        @Override
        public Runnable after(long ms, Runnable what) {
            Timer timer = new Timer((int) ms, e -> what.run());
            timer.setRepeats(false);
            timer.start();
            return timer::stop;
        }
    };

    private static final Runnable NOTHING = () -> {
    };

    private final Supplier<OnAirReport> station;
    private final Consumer<OnAirReport> send;
    private final Timers timers;

    /** What the server has, or null when it has nothing, or a {@code QRT}. */
    private OnAirReport last;
    private boolean settling;
    private Runnable stopSettling = NOTHING;
    private Runnable stopNext = NOTHING;
    private Runnable stopCq = NOTHING;
    /** The 5 minutes were over while a change was settling. */
    private boolean due;
    private boolean cq;
    private long cqEndsMs;
    private boolean closed;

    /**
     * @param station what there is to report now, or null while the station isn't on the air or reports are off
     * @param send    doesn't block
     */
    public OnAirReporter(Supplier<OnAirReport> station, Consumer<OnAirReport> send) {
        this(station, send, SWING);
    }

    OnAirReporter(Supplier<OnAirReport> station, Consumer<OnAirReport> send, Timers timers) {
        this.station = station;
        this.send = send;
        this.timers = timers;
    }

    /** Something that is reported has changed, or may have. */
    public void changed() {
        if (closed) {
            return;
        }
        stopSettling.run();
        settling = true;
        stopSettling = timers.after(SETTLE_MS, this::settled);
    }

    /** The frequency or the modem's tones have changed. The CQ was on the old one. */
    public void retuned() {
        endCq();
        changed();
    }

    public void linkStarted() {
        endCq();
        changed();
    }

    /** The modem has taken a CQ. */
    public void cqSent() {
        if (closed) {
            return;
        }
        endCq();
        cq = true;
        cqEndsMs = timers.nowMs() + CQ_MS;
        stopCq = timers.after(CQ_MS, this::cqOver);
        reportNow();
    }

    /** A call or an FEC send is over. That only counts when the list has it. */
    public void passed() {
        if (last != null && last.isPassing()) {
            changed();
        }
    }

    /** Off the air for good, or until the next change. Tells the server at once if it has this station. */
    public void quit() {
        stopWaiting();
        stopNext.run();
        endCq();
        if (last != null) {
            OnAirReport over = last.doing(OnAirReport.QRT);
            last = null;
            send.accept(over);
        }
    }

    /** As {@link #quit}, and nothing goes out after it. */
    public void close() {
        quit();
        closed = true;
    }

    private void settled() {
        settling = false;
        OnAirReport now = now();
        if (now == null) {
            quit();
        } else if (due || !now.equals(last)) {
            report(now);
        }
    }

    private void fiveMinutesOver() {
        due = true;
        if (!settling) {
            settled();
        }
    }

    private void cqOver() {
        cq = false;
        if (last != null && last.activity().equals(OnAirReport.CQ)) {
            reportNow();
        }
    }

    private void reportNow() {
        stopWaiting();
        OnAirReport now = now();
        if (now == null) {
            quit();
        } else {
            report(now);
        }
    }

    private void report(OnAirReport now) {
        stopWaiting();
        last = now;
        stopNext.run();
        stopNext = timers.after(EVERY_MS, this::fiveMinutesOver);
        send.accept(now);
    }

    private void stopWaiting() {
        stopSettling.run();
        settling = false;
        due = false;
    }

    private void endCq() {
        stopCq.run();
        cq = false;
    }

    private OnAirReport now() {
        OnAirReport now = station.get();
        // By the clock too, because the 5 minutes since the last report can be over a moment before the CQ's.
        return now != null && cq && timers.nowMs() < cqEndsMs ? now.doing(OnAirReport.CQ) : now;
    }
}
