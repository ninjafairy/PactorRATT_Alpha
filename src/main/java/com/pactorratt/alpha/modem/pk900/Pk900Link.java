package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.LinkState.Speed;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what a PK-900 sends into events, and polls it for what it doesn't send.
 *
 * <p>With UBIT 10 on, the TNC pushes a {@code $50} frame each time its activity changes, and says when a
 * link starts and ends. It doesn't push its mode, the ISS/IRS role or the speed, so each push is
 * followed by an {@code OP} poll.
 *
 * <p>One change is not pushed at all: while this end is IRS and idle, a changeover leaves the activity
 * at idle. So then {@code OP} is polled once a Pactor cycle.
 */
final class Pk900Link {

    /** Sends {@code OP} and waits for the reply, which comes back through {@link #hostEvent}. */
    @FunctionalInterface
    interface Poll {
        void send() throws IOException, InterruptedException;
    }

    /** Told when a call or link is over, however it ended, so Listen can be put back. */
    private final Runnable freed;

    /** From IRS and idle to the first cycle that is counted. */
    static final int IDLE_WATCH_ARM_MS = 200;
    static final int CYCLE_MS = 1_250;
    static final int LONGPATH_CYCLE_MS = 1_400;

    /** Pactor monitor data, which is where connect frames are printed. */
    private static final int CTL_MONITOR = 0x3F;
    private static final Pattern CONNECT_FRAME = Pattern.compile("^>(.*) <C>$");
    private static final String CONNECT_MARK = "<C>";
    private static final Pattern VIA_LONGPATH = Pattern.compile("(?i)\\s+via LONGPATH$");

    private final ModemListener listener;
    /** UBIT 10 status bytes. */
    static final int IDLE = 0x33;
    static final int TRAFFIC = 0x34;

    private final Poll poll;
    private final DebugLog debugLog;
    private final Consumer<String> monitorNote;
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "pk900-poll");
        t.setDaemon(true);
        return t;
    });
    /** A poll is waiting to be sent, so another push needs no poll of its own. */
    private final AtomicBoolean pollWaiting = new AtomicBoolean();
    private volatile boolean stopped;

    // What the TNC has said so far. Guarded by this.
    private boolean calling;
    private boolean linked;
    private String peer = "";
    private boolean longPath;
    /** A {@code Timeout} came during the link. {@code DISCONNECTED:} follows it. */
    private boolean timedOut;
    /** {@code OP} has shown this link. Until then, a reply may be from just before it. */
    private boolean seenInOpmode;
    private int repliesWithoutLink;
    private Role role;
    private Activity activity;
    /** How many times idle has been pushed. */
    private int idles;
    /** How many times a call or link has begun or ended. */
    private int news;
    private ScheduledFuture<?> idleWatch;

    Pk900Link(ModemListener listener, Poll poll, Runnable freed, DebugLog debugLog, Consumer<String> monitorNote) {
        this.freed = freed;
        this.listener = listener;
        this.poll = poll;
        this.debugLog = debugLog;
        this.monitorNote = monitorNote;
    }

    /** No more events or polls. A poll already on its way is left to finish. */
    synchronized void stop() {
        stopped = true;
        linked = false;
        watchIdleIrs();
        poller.shutdown();
    }

    /** A call is starting, so whatever link there was is over. */
    synchronized void calling() {
        news++;
        calling = true;
        linked = false;
        timedOut = false;
        watchIdleIrs();
    }

    /** The call or link was given up from this end. Says so if the TNC hasn't. */
    synchronized void abandoned() {
        news++;
        calling = false;
        if (linked) {
            end("aborted");
        }
        watchIdleIrs();
    }

    /** The TNC has stopped calling, and what it said about that was missed. */
    synchronized void callOver() {
        if (calling) {
            news++;
            calling = false;
            listener.callFailed("The modem has stopped calling (no $50 Timeout)");
            freed.run();
        }
    }

    /** Another number than before: a call or link has begun or ended since. */
    synchronized int news() {
        return news;
    }

    synchronized boolean isCalling() {
        return calling;
    }

    synchronized boolean busy() {
        return calling || linked;
    }

    synchronized boolean linked() {
        return linked;
    }

    /** False too while the role isn't known. */
    synchronized boolean sending() {
        return role == Role.ISS;
    }

    synchronized int idles() {
        return idles;
    }

    /** Waits for an idle push after the first {@code seen}. @return false if none came in time */
    synchronized boolean awaitIdle(int seen, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (idles == seen) {
            long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (left <= 0 || stopped) {
                return false;
            }
            wait(left);
        }
        return true;
    }

    private void end(String detail) {
        news++;
        linked = false;
        timedOut = false;
        listener.linkDown(detail);
        freed.run();
    }

    /** On the session's reader thread. */
    synchronized void hostEvent(HostEvent event) {
        if (stopped) {
            return;
        }
        switch (event.type()) {
            case ERROR -> listener.connectionLost(event.message());
            case COMMAND_RESPONSE -> {
                OpmodeParser.Decoded reply = OpmodeParser.decode(event.frame());
                if (reply != null) {
                    opmode(reply);
                }
            }
            case LINK_MESSAGE -> linkMessage(event.frame());
            case INBOUND_DATA -> text(event.frame());
            default -> {
            }
        }
    }

    private void text(HostFrameCodec.Frame frame) {
        if (frame.payload.length == 0) {
            return;
        }
        String text = new String(frame.payload, StandardCharsets.ISO_8859_1);
        // The TNC prints a whole connect frame in one block. Other text is split anywhere.
        String line = text.strip();
        if (frame.ctl == CTL_MONITOR && line.endsWith(CONNECT_MARK)) {
            Matcher call = CONNECT_FRAME.matcher(line);
            listener.connectFrameHeard(call.matches() ? call.group(1).strip().toUpperCase(Locale.ROOT) : "", text);
            return;
        }
        listener.textReceived(text);
    }

    private void linkMessage(HostFrameCodec.Frame frame) {
        int status = LinkMessageParser.ubit10StatusByte(frame);
        String connected = LinkMessageParser.connectedPeer(frame);
        String disconnected = LinkMessageParser.disconnectedPeer(frame);
        if (status >= 0) {
            activity = activity(status);
            if (activity == Activity.IDLE) {
                idles++;
                notifyAll();
            }
            listener.stateChanged(LinkState.of(activity));
            pollSoon();
        } else if (connected != null) {
            news++;
            calling = false;
            linked = true;
            peer = VIA_LONGPATH.matcher(connected).replaceFirst("");
            longPath = !peer.equals(connected);
            timedOut = false;
            seenInOpmode = false;
            repliesWithoutLink = 0;
            role = null;
            listener.linkUp(peer, longPath);
        } else if (disconnected != null) {
            end(timedOut ? "Timeout (" + disconnected + ")" : "DISCONNECTED: " + disconnected);
        } else if (LinkMessageParser.isTimeout(frame)) {
            // The same words mean two things: the link timed out, or a call got no answer.
            if (linked) {
                timedOut = true;
                debugLog.info("Link Timeout");
            } else {
                news++;
                calling = false;
                listener.callFailed("Call Timeout ($50)");
                freed.run();
            }
        }
        watchIdleIrs();
    }

    private void opmode(OpmodeParser.Decoded reply) {
        LinkState state = state(reply);
        if (state.role() != null && state.mode() == Mode.ARQ) {
            role = state.role();
        }
        // The activity is left out: UBIT 10 is never behind, and this reply can be.
        listener.stateChanged(new LinkState(state.mode(), state.modeName(), state.role(), null, state.speed()));
        if (linked) {
            if (state.mode() == Mode.ARQ) {
                seenInOpmode = true;
            } else if (seenInOpmode || ++repliesWithoutLink >= 2) {
                // Only when DISCONNECTED: was missed, or the link was aborted, which sends none.
                String shown = reply.wLabel == null ? state.modeName() : reply.wLabel;
                end("OPMODE " + shown + " (no $50 DISCONNECTED)");
            }
        }
        watchIdleIrs();
    }

    private void pollSoon() {
        if (stopped || !pollWaiting.compareAndSet(false, true)) {
            return;
        }
        poller.execute(() -> {
            // Cleared first, so a push during the round trip gets a poll after it.
            pollWaiting.set(false);
            if (stopped) {
                return;
            }
            try {
                poll.send();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                debugLog.info("OP poll failed: " + e.getMessage());
            }
        });
    }

    /** Starts or stops the idle watch. One that is running is left alone, so it keeps its rhythm. */
    private void watchIdleIrs() {
        boolean wanted = linked && role != Role.ISS && activity == Activity.IDLE;
        if (!wanted) {
            if (idleWatch != null) {
                idleWatch.cancel(false);
                idleWatch = null;
            }
        } else if (idleWatch == null) {
            int cycle = longPath ? LONGPATH_CYCLE_MS : CYCLE_MS;
            idleWatch = poller.scheduleAtFixedRate(() -> {
                monitorNote.accept("idle watchdog");
                pollSoon();
            }, IDLE_WATCH_ARM_MS + cycle, cycle, TimeUnit.MILLISECONDS);
        }
    }

    static LinkState state(OpmodeParser.Decoded reply) {
        if (reply == null) {
            return LinkState.UNKNOWN;
        }
        Mode mode = reply.isPactorFec() ? Mode.FEC
                : reply.isPactorListen() ? Mode.LISTEN
                : reply.isPactorStandby() || reply.isPactorArq() && reply.standby ? Mode.STANDBY
                : reply.isPactorArq() ? Mode.ARQ
                : Mode.OTHER;
        Integer status = OpmodeParser.wByte(reply.wLabel);
        return new LinkState(mode, reply.modeName,
                reply.transmit == null ? null : reply.transmit ? Role.ISS : Role.IRS,
                status == null ? null : activity(status),
                reply.pactorBaud == null ? null : new Speed(reply.pactorBaud.toString(), reply.pactorBaud));
    }

    /** @param status {@code $30} to {@code $37}, from UBIT 10 or {@code OP} */
    private static Activity activity(int status) {
        return switch (status) {
            case 0x30 -> Activity.STANDBY;
            case 0x31 -> Activity.PHASING;
            case 0x32 -> Activity.CHANGEOVER;
            case IDLE -> Activity.IDLE;
            case TRAFFIC -> Activity.TRAFFIC;
            case 0x35 -> Activity.ERROR;
            case 0x36 -> Activity.REQUEST;
            default -> Activity.SYNC;
        };
    }
}
