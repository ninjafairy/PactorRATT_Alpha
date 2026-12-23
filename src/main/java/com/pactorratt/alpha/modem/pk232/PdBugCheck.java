package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.hostmode.HostFrameCodec;
import com.pactorratt.alpha.hostmode.LinkMessageParser;
import com.pactorratt.alpha.modem.ToolHost;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Checks whether the TNC ignores the repeat count in {@code PD n,x} ({@code docs/BugsQuirks.md}): sends 32
 * characters three times over and times the transmission, from the first Traffic report to the next Idle.
 *
 * <p>Closing the window doesn't stop a transmission. The check stays busy until it is over, and its result
 * isn't shown in a window opened meanwhile. All on the event thread, except where it says otherwise.
 */
final class PdBugCheck {

    /** 100 baud, 3 repeats. */
    private static final String COMMAND = "PD1,3";
    private static final int CHARACTERS = 32;
    /** One pass: the repeat count was ignored. */
    private static final long BUG_MIN_MS = 3_500;
    private static final long BUG_MAX_MS = 4_500;
    /** Three passes. */
    private static final long OK_MIN_MS = 11_000;
    private static final long OK_MAX_MS = 13_000;

    private enum Step {
        IDLE("Ready"), SENDING("Sending " + COMMAND + "…"), WAITING("Waiting for Traffic"), TIMING("Traffic");

        private final String shown;

        Step(String shown) {
            this.shown = shown;
        }
    }

    private Step step = Step.IDLE;
    private long trafficNanos;
    /** The open window, or null. */
    private PdBugCheckWindow window;
    /** The window this run belongs to was closed. */
    private boolean abandoned;
    private Runnable stopWatching;

    JFrame open(ToolHost host) {
        PdBugCheckWindow[] made = new PdBugCheckWindow[1];
        made[0] = new PdBugCheckWindow(() -> start(host), () -> closed(made[0]));
        window = made[0];
        if (step != Step.IDLE) {
            window.holdForInProgress(step.shown);
        }
        return window;
    }

    private void closed(PdBugCheckWindow which) {
        if (window == which) {
            window = null;
        }
        abandoned = step != Step.IDLE;
    }

    /** Works during a link or while listening too, and doesn't put the TNC back in Listen afterwards. */
    private void start(ToolHost host) {
        if (step != Step.IDLE || window == null) {
            return;
        }
        if (!host.connected() || !(host.modem() instanceof Pk232ModemDriver tnc) || !tnc.isOpen()) {
            window.noteNotConnected();
            return;
        }
        String text = ThreadLocalRandom.current().ints(CHARACTERS, 0x20, 0x7F)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        step = Step.SENDING;
        abandoned = false;
        stopWatching = host.watch(new Reports(host));
        window.beginRun(text);
        Thread worker = new Thread(() -> {
            String failure = null;
            try {
                tnc.sendUnwatchedFec(COMMAND, text.getBytes(StandardCharsets.US_ASCII));
                host.debugLog().info("PD bug check sent " + COMMAND + " + " + CHARACTERS + " chars + CTRL-D");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failure = "PD bug check interrupted.";
            } catch (IOException e) {
                failure = Pk232ModemDriver.reason(e);
            }
            String failed = failure;
            SwingUtilities.invokeLater(() -> sent(host, failed));
        }, "pd-bug-check");
        worker.setDaemon(true);
        worker.start();
    }

    private void sent(ToolHost host, String failure) {
        if (failure != null) {
            fail(host, failure);
        } else if (step == Step.SENDING) {
            show(Step.WAITING);
        }
    }

    private void show(Step now) {
        step = now;
        if (window != null && !abandoned) {
            window.setStatus(now.shown);
        }
    }

    /** What the TNC reports while a check runs. */
    private final class Reports implements ToolHost.Watcher {

        private final ToolHost host;
        private final HostFrameCodec.FrameParser received = new HostFrameCodec.FrameParser();

        private Reports(ToolHost host) {
            this.host = host;
        }

        /** Timed here, on the reader thread, before the wait for the event thread. */
        @Override
        public void traffic(boolean transmit, byte[] bytes) {
            if (transmit) {
                return;
            }
            long now = System.nanoTime();
            for (byte b : bytes) {
                HostFrameCodec.Frame frame = received.feed(b);
                int status = frame == null ? -1 : LinkMessageParser.ubit10StatusByte(frame);
                if (status == Pk232Link.TRAFFIC || status == Pk232Link.IDLE) {
                    SwingUtilities.invokeLater(() -> reported(host, status, now));
                }
            }
        }

        @Override
        public void disconnected() {
            fail(host, "Host session closed.");
        }
    }

    /** Traffic starts the clock and the next Idle stops it. Anything before the text was accepted is ignored. */
    private void reported(ToolHost host, int status, long nanos) {
        if (status == Pk232Link.TRAFFIC && step == Step.WAITING) {
            trafficNanos = nanos;
            show(Step.TIMING);
        } else if (status == Pk232Link.IDLE && step == Step.TIMING) {
            long ms = Math.round((nanos - trafficNanos) / 1_000_000.0);
            boolean bug = ms >= BUG_MIN_MS && ms <= BUG_MAX_MS;
            boolean ok = ms >= OK_MIN_MS && ms <= OK_MAX_MS;
            String verdict = bug ? "BUG PRESENT" : ok ? "PD OK" : "Unexpected Runtime";
            host.debugLog().info("PD bug check " + verdict + " " + ms + " ms" + (abandoned ? " (window closed)" : ""));
            over();
            if (window != null && abandoned) {
                window.releaseAfterDroppedWatch();
            } else if (window != null) {
                window.showVerdict(verdict, bug ? Color.RED : ok ? new Color(0x00, 0x80, 0x00) : Color.BLUE, ms);
            }
        }
    }

    private void fail(ToolHost host, String why) {
        if (step == Step.IDLE) {
            return;
        }
        host.debugLog().info("PD bug check failed: " + why);
        over();
        if (window != null) {
            window.showFailure(why);
        }
    }

    private void over() {
        step = Step.IDLE;
        stopWatching.run();
    }
}
