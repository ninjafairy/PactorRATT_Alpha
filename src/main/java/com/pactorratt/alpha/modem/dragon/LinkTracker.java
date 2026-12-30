package com.pactorratt.alpha.modem.dragon;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.util.DebugLog;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the modem's news into events. The modem says when a link starts and ends, in words. Its status, which
 * is read all the time, says whether it is calling, linked or sending FEC, and is the way to notice an end it
 * didn't announce. The words and the times are those of a real PTC-II and PTC-IIe, because the P4dragon's manual only
 * has the start of one: {@code CONNECTED to... etc}.
 */
final class LinkTracker {

    /** Such as {@code (31) CONNECTED to N0CALL}. */
    private static final Pattern LINK_NEWS = Pattern.compile(
            "(?i)(DISCONNECTED fm|LINK FAILURE with|BUSY fm|CONNECTED to)\\s*(\\S*)");

    /** From the call to the status showing it. */
    static final long CALL_START_MS = 6_000;
    /** How long the status may show no link before that counts. The words about it can come a moment later. */
    static final long NOT_LINKED_MS = 2_000;
    /**
     * How long a call may still show after the modem said that it is over. It sends its callsign in Morse then
     * ({@code CWID}): 3.4 s for five characters at 100 a minute, and 26 s for eight at 40, the slowest.
     */
    static final long MORSE_ID_MS = 30_000;

    private final ModemListener listener;
    private final DebugLog debugLog;

    // Guarded by this.
    private boolean stopped;
    private Status last;
    private boolean calling;
    private String called = "";
    /** How the call ended, from the modem saying so until it has stopped. Null otherwise. */
    private String callEnd;
    private long callEndSince;
    private boolean longPath;
    private boolean linked;
    /** This link began with a call from this end. */
    private boolean weCalled;
    /** The status has shown the present call or link. */
    private boolean seen;
    /** Since when it hasn't. */
    private long notSeenSince;
    /** What is being sent, from the start command until the modem is out of FEC. */
    private Fec fec;
    private boolean fecSeen;

    LinkTracker(ModemListener listener, DebugLog debugLog) {
        this.listener = listener;
        this.debugLog = debugLog;
    }

    /** No more events. */
    synchronized void stop() {
        stopped = true;
        notifyAll();
    }

    // ---- what this end does

    synchronized void calling(String callsign, boolean longPath) {
        calling = true;
        called = callsign;
        callEnd = null;
        this.longPath = longPath;
        linked = false;
        seen = false;
        notSeenSince = System.nanoTime();
    }

    /** The call or link was given up from this end. Says so if the modem hasn't. */
    synchronized void abandoned() {
        calling = false;
        if (linked) {
            end("aborted");
        }
    }

    /** It couldn't be stopped after all, so its end is news. */
    synchronized void callGoesOn() {
        if (!linked) {
            calling = true;
            callEnd = null;
            seen = true;
            notSeenSince = System.nanoTime();
        }
    }

    synchronized void sendingFec(Fec how) {
        fec = how;
        fecSeen = false;
    }

    /** It didn't start, so no event says that it ended. */
    synchronized void fecFailed() {
        fec = null;
    }

    /** It failed, but couldn't be stopped, so its end is news after all. That comes at the first status without FEC. */
    synchronized void fecGoesOn(Fec how) {
        fec = how;
        fecSeen = true;
    }

    // ---- what the program and driver ask

    synchronized boolean linked() {
        return linked;
    }

    synchronized boolean isCalling() {
        return calling;
    }

    /** In a call or a link that isn't over yet. */
    synchronized boolean busy() {
        return calling || linked;
    }

    synchronized boolean weCalled() {
        return weCalled;
    }

    /**
     * The link went to the other station and back, too fast to show in the status. Whoever waits for it to come back has to
     * hear about that.
     */
    synchronized void handedBack() {
        if (stopped || !linked || last == null) {
            return;
        }
        LinkState now = last.state(fec);
        listener.stateChanged(new LinkState(now.mode(), now.modeName(), LinkState.Role.IRS, now.activity(), now.speed()));
        listener.stateChanged(now);
    }

    synchronized boolean sending() {
        return last != null && last.sending();
    }

    /** Waits until the modem is sending FEC. @return false if it isn't by then */
    synchronized boolean awaitFec(long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000;
        while (!fecSeen && !stopped) {
            long left = (deadline - System.nanoTime()) / 1_000_000;
            if (left <= 0) {
                return false;
            }
            wait(left);
        }
        return fecSeen;
    }

    // ---- what the modem says

    /** Text on the Pactor channel, from a link or heard while listening. */
    synchronized void text(String text) {
        if (!stopped && !text.isEmpty()) {
            listener.textReceived(text);
        }
    }

    /** What it says about a link. After FEC it also names the station it was last linked with, as disconnected. */
    synchronized void linkNews(String text) {
        debugLog.info("Link news: " + text);
        Matcher news = LINK_NEWS.matcher(text);
        if (stopped || !news.find()) {
            return;
        }
        String detail = news.group().strip();
        if (news.group(1).toUpperCase(Locale.ROOT).startsWith("CONNECTED")) {
            boolean ours = calling;
            weCalled = ours;
            calling = false;
            linked = true;
            seen = false;
            notSeenSince = System.nanoTime();
            // The marks for a long path and for a Robust Connect (manual, Connect).
            String peer = news.group(2).replaceFirst("^[!;%]", "");
            boolean marked = news.group(2).startsWith("!") || news.group(2).startsWith(";");
            listener.linkUp(peer, marked || ours && longPath);
        } else if (linked) {
            end(detail);
        } else if (calling && seen && callEnd == null && news.group(2).equalsIgnoreCase(called)) {
            // It says so while it is still sending the last packet.
            callEnd = detail;
            callEndSince = System.nanoTime();
        }
    }

    /** @param asked true when the program wants to hear it, new or not */
    synchronized LinkState status(Status now, boolean asked) {
        LinkState state = now.state(fec);
        if (stopped) {
            return state;
        }
        if (asked || last == null || !state.equals(last.state(fec))) {
            listener.stateChanged(state);
        }
        last = now;
        if (calling && callEnd != null
                && (state.mode() != Mode.ARQ || System.nanoTime() - callEndSince > MORSE_ID_MS * 1_000_000)) {
            calling = false;
            listener.callFailed(callEnd);
        }
        if (state.mode() == Mode.ARQ) {
            seen = true;
            notSeenSince = System.nanoTime();
        } else if (calling && elapsed() > (seen ? NOT_LINKED_MS : CALL_START_MS)) {
            calling = false;
            listener.callFailed("the modem is in " + state.modeName());
        } else if (linked && elapsed() > NOT_LINKED_MS) {
            end("the modem is in " + state.modeName());
        }
        if (fec != null && state.mode() == Mode.FEC) {
            fecSeen = true;
            notifyAll();
        } else if (fec != null && fecSeen) {
            fec = null;
            listener.fecEnded();
        }
        return state;
    }

    private long elapsed() {
        return (System.nanoTime() - notSeenSince) / 1_000_000;
    }

    private void end(String detail) {
        linked = false;
        listener.linkDown(detail);
    }
}
