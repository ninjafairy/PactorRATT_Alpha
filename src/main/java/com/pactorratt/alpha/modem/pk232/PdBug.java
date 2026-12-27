package com.pactorratt.alpha.modem.pk232;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Whether a TNC ignores the repeat count in {@code PD n,x} ({@code docs/BugsQuirks.md}). To find out, it is
 * sent 32 characters three times over, and the transmission is timed from the first Traffic report to the
 * next Idle.
 */
final class PdBug {

    /** 100 baud, 3 repeats. */
    static final String COMMAND = "PD1,3";
    static final int CHARACTERS = 32;
    /** One pass: the repeat count was ignored. */
    private static final long BUG_MIN_MS = 3_500;
    private static final long BUG_MAX_MS = 4_500;
    /** Three passes. */
    private static final long OK_MIN_MS = 11_000;
    private static final long OK_MAX_MS = 13_000;

    enum Verdict { BUG, OK, UNCLEAR }

    private PdBug() {
    }

    static Verdict verdict(long ms) {
        return ms >= BUG_MIN_MS && ms <= BUG_MAX_MS ? Verdict.BUG
                : ms >= OK_MIN_MS && ms <= OK_MAX_MS ? Verdict.OK
                : Verdict.UNCLEAR;
    }

    /** Random, so that compression could hardly shorten it. It is off during the check anyway. */
    static String text() {
        return ThreadLocalRandom.current().ints(CHARACTERS, 0x20, 0x7F)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    /** Times one transmission. {@link #heard} is for the session's reader thread, so no other thread delays it. */
    static final class Stopwatch {

        private boolean running;
        private long traffic;
        private long idle;

        /** Counts from now on. Reports from before the text was accepted are about something else. */
        synchronized void start() {
            running = true;
        }

        synchronized void heard(HostEvent event) {
            if (!running || event.type() != HostEvent.Type.LINK_MESSAGE) {
                return;
            }
            int status = LinkMessageParser.ubit10StatusByte(event.frame());
            if (status == Pk232Link.TRAFFIC && traffic == 0) {
                traffic = System.nanoTime();
            } else if (status == Pk232Link.IDLE && traffic != 0 && idle == 0) {
                idle = System.nanoTime();
            }
            notifyAll();
        }

        /** @return true once it is sending */
        synchronized boolean awaitTraffic(long ms) throws InterruptedException {
            if (traffic == 0) {
                wait(ms);
            }
            return traffic != 0;
        }

        /** @return true once it has sent everything */
        synchronized boolean awaitIdle(long ms) throws InterruptedException {
            if (idle == 0) {
                wait(ms);
            }
            return idle != 0;
        }

        synchronized long millis() {
            return TimeUnit.NANOSECONDS.toMillis(idle - traffic);
        }
    }
}
