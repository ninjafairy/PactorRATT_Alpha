package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.LinkState.Speed;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.util.DebugLog;

import java.util.function.LongSupplier;

/**
 * Turns the modem's reports into events. It says by itself when a link starts and ends (3.6), which end is sending,
 * and when it is back in standby ({@code $807A}, 3.5).
 *
 * <p>A report can be missing, come twice, or be worded in another way than E2005 has it. So an end is noticed in three
 * ways, whichever comes first: the report about the link, standby, and the lights on its front ({@code $807D}), which
 * are asked for every few seconds. Only the first of them becomes an event.
 */
final class LinkTracker implements TextFeeder.Turn {

    // What $807A says.
    private static final int IDLE = 0x00;
    private static final int TRAFFIC = 0x01;
    private static final int REPEAT = 0x02;
    private static final int ERROR = 0x03;
    private static final int PHASING = 0x04;
    private static final int CHANGEOVER = 0x05;
    private static final int AT_100 = 0x08;
    private static final int AT_200 = 0x09;
    private static final int HUFFMAN_ON = 0x0A;
    private static final int HUFFMAN_OFF = 0x0B;
    private static final int SENDING_END = 0x0E;
    /** By the table this is AMTOR's FEC, but the example of a P-MODE one (4.8) has it. */
    private static final int SENDING_FEC_IN_EXAMPLE = 0x12;
    private static final int SENDING_FEC = 0x14;

    // The lights: STBY, CALL, LINK, ERROR, TX and RX, from bit 5 down (3.5).
    private static final int STANDBY_LIGHT = 0x20;
    static final int CALL_LIGHT = 0x10;
    static final int LINK_LIGHT = 0x08;
    static final int TRANSMIT_LIGHT = 0x02;

    /** From standby to the end of a call or link, when no report gives the reason. That may come a moment later. */
    private static final long REASON_MS = 1_000;
    /** How long the lights have to say the same. They are asked for every 5 s, and twice in a row must be enough. */
    private static final long LIGHTS_MS = 4_000;
    /** After this long without a report of which end is sending, it goes by who called. */
    private static final long ROLE_MS = 4_000;
    /** A call takes 80 tries of up to 1.4 s, which is long path. */
    private volatile long longestCallMs = 130_000;
    /** From {@code $8007} to the end of an FEC send. All that is left by then is a block or two. */
    private static final long LONGEST_FEC_END_MS = 30_000;

    private enum Doing { NOTHING, CALLING, LINKED, FEC }

    private final ModemListener listener;
    private final DebugLog debugLog;
    private final LongSupplier clock;

    // Guarded by this.
    /** Events go to the listener. What happens before is kept for then. */
    private boolean telling;
    private Doing doing = Doing.NOTHING;
    private long since;
    /** The modem has taken the command for it. What it says before that is still about the last one. */
    private boolean started;
    private String called = "";
    private boolean longPath;
    /** The user has given up the call, so its end is no news. */
    private boolean cancelled;
    /** This end started the present link. */
    private boolean calledIt;
    private String peer = "";
    private Role role;
    private Activity activity;
    private Speed speed;
    private Fec fec;
    /** It has said that it is sending FEC. */
    private boolean fecSeen;
    /** Since when it has been back in standby while this is still going on, or 0. */
    private long standbySince;
    /** Since when an FEC send should be ending, or 0. */
    private long endingSince;
    /** The lights have shown what is going on. If they never do, they can't say that it is over either. */
    private boolean lightSeen;
    /** Since when they have shown something else, or 0. */
    private long otherLightSince;
    /** What it does when nothing is going on. */
    private Mode resting;
    private String restingName;
    /** The last text ended with a CR. */
    private boolean lineEnded;

    // Read by the text feeder, which must not wait.
    private volatile boolean ours;
    private volatile int turn;
    private volatile int session;

    /** The modem ends a call by itself before this. */
    void longestCall(long ms) {
        longestCallMs = ms;
    }

    LinkTracker(ModemListener listener, DebugLog debugLog) {
        this(listener, debugLog, () -> System.nanoTime() / 1_000_000);
    }

    /** @param clock in milliseconds */
    LinkTracker(ModemListener listener, DebugLog debugLog, LongSupplier clock) {
        this.listener = listener;
        this.debugLog = debugLog;
        this.clock = clock;
        rests(null, null);
    }

    /** From now on, events are told. A link that came up during the setup is the first. */
    synchronized void start() {
        telling = true;
        turnMayHaveChanged();
        if (doing == Doing.LINKED) {
            listener.linkUp(peer, false);
        }
        tell(state());
    }

    /** No more events. */
    synchronized void stop() {
        telling = false;
        ours = false;
        notifyAll();
    }

    // ---- what this end does

    synchronized void calling(String callsign, boolean longPath) {
        begin(Doing.CALLING, false);
        called = callsign;
        this.longPath = longPath;
    }

    synchronized void sendingFec(Fec how) {
        begin(Doing.FEC, false);
        fec = how;
    }

    /** The modem didn't start with it, so no event says that it ended. */
    synchronized void didNotStart() {
        begin(Doing.NOTHING, false);
    }

    /** It failed, but the modem couldn't be stopped, so its end is news after all. */
    synchronized void callGoesOn(String callsign, boolean longPath) {
        calling(callsign, longPath);
        goesOn();
    }

    /** The same for FEC. If no end is reported, {@link #overdue} sees to it. */
    synchronized void fecGoesOn(Fec how) {
        sendingFec(how);
        goesOn();
        fecSeen = true;
        endingSince = now();
    }

    /** What the modem says from now on is about this, and the standby light alone is enough for its end. */
    private void goesOn() {
        started = true;
        lightSeen = true;
    }

    /** Before the modem is told, because it reports the end right behind the confirmation. */
    synchronized void cancelling() {
        cancelled = doing == Doing.CALLING;
    }

    /** Given up from this end, and the modem has confirmed it. Says so if it hasn't been said. */
    synchronized void abandoned() {
        if (doing == Doing.CALLING) {
            // The program knows: it asked for this.
            begin(Doing.NOTHING, false);
        } else {
            over("aborted");
        }
    }

    // ---- what the program and the driver ask

    synchronized boolean busy() {
        return doing != Doing.NOTHING;
    }

    synchronized boolean isCalling() {
        return doing == Doing.CALLING;
    }

    synchronized boolean linked() {
        return doing == Doing.LINKED;
    }

    /** Null without a link, or until it is known. */
    synchronized Role role() {
        return doing == Doing.LINKED ? role : null;
    }

    @Override
    public boolean ours() {
        return ours;
    }

    @Override
    public int number() {
        return turn;
    }

    @Override
    public int session() {
        return session;
    }

    /** Counted from here, because the modem may never confirm it. Then nothing else would end an FEC send. */
    @Override
    public synchronized void ending(Command with) {
        if (doing == Doing.FEC && with == Command.DISCONNECT) {
            endingSince = now();
        }
    }

    /** Waits until the modem is sending FEC. @return false if it isn't by then */
    synchronized boolean awaitFec(long ms) throws InterruptedException {
        if (!fecSeen) {
            wait(ms);
        }
        return fecSeen;
    }

    /** True for something that should have ended long ago, so that it doesn't go on transmitting unnoticed. */
    synchronized boolean overdue() {
        return doing == Doing.CALLING && elapsed(since) > longestCallMs
                || doing == Doing.FEC && endingSince != 0 && elapsed(endingSince) > LONGEST_FEC_END_MS;
    }

    synchronized void noEndReported() {
        over("the modem didn't report an end");
    }

    /** What it is doing, as far as it has said. */
    synchronized LinkState state() {
        return switch (doing) {
            case NOTHING -> new LinkState(resting, restingName, null, resting == null ? null : Activity.STANDBY, null);
            case CALLING -> new LinkState(Mode.ARQ, "calling", null, Activity.PHASING, null);
            case LINKED -> new LinkState(Mode.ARQ, "P-MODE link", role, activity, speed);
            case FEC -> new LinkState(Mode.FEC, "P-MODE FEC", null, fecSeen ? Activity.TRAFFIC : null,
                    speed(fec.speed()));
        };
    }

    /** The program asked, so it hears it whether it is new or not. */
    synchronized LinkState tellState() {
        LinkState now = state();
        tell(now);
        return now;
    }

    // ---- what the modem says

    synchronized void report(Report report) {
        switch (report.code()) {
            case Report.TEXT -> received(report.with());
            case Report.LINKED -> linked(report.with().strip());
            case Report.DISCONNECTED -> ended("the link was disconnected");
            case Report.LINK_FAILED -> ended("the link failed");
            case Report.STATUS -> status(report.value(0));
            default -> repeated(report.code());
        }
    }

    /** The modem repeats a command once it has carried it out. */
    private void repeated(int command) {
        if (doing == Doing.CALLING && (command == Command.CALL.code || command == Command.CALL_LONG_PATH.code)
                || doing == Doing.FEC && command == Command.FEC.code) {
            started = true;
        } else if (doing == Doing.FEC && command == Command.DISCONNECT.code) {
            endingSince = now();
        }
    }

    /**
     * A line ends with CR, LF or both, and the two can arrive apart. The program would take them for two ends then, so
     * the LF is left out.
     */
    private void received(String text) {
        String lines = lineEnded && text.startsWith("\n") ? text.substring(1) : text;
        lineEnded = text.endsWith("\r");
        if (telling && !lines.isEmpty()) {
            listener.textReceived(lines.replace("\r\n", "\r"));
        }
    }

    /** @param who empty when the modem doesn't say */
    private void linked(String who) {
        if (doing == Doing.LINKED) {
            if (who.isEmpty() || who.equalsIgnoreCase(peer)) {
                return;
            }
            over("another link started");
        }
        boolean ours = doing == Doing.CALLING;
        // What it said about this link before it said that there is one still counts: it says each thing only once.
        Role knownRole = role;
        Activity knownActivity = activity;
        Speed knownSpeed = speed;
        begin(Doing.LINKED, true);
        role = knownRole;
        activity = knownActivity;
        speed = knownSpeed;
        calledIt = ours;
        peer = who.isEmpty() && ours ? called : who;
        turnMayHaveChanged();
        if (telling) {
            listener.linkUp(peer, ours && longPath);
        }
        tell(state());
    }

    private void ended(String detail) {
        if (started) {
            over(detail);
        }
    }

    private void status(int value) {
        if (value != Report.STANDBY && value != Report.STANDBY_LISTENING) {
            standbySince = 0;
        }
        switch (value) {
            case IDLE -> does(Activity.IDLE);
            case TRAFFIC -> does(Activity.TRAFFIC);
            case REPEAT -> does(Activity.REQUEST);
            case ERROR -> does(Activity.ERROR);
            case PHASING -> does(Activity.PHASING);
            case CHANGEOVER -> does(Activity.CHANGEOVER);
            case AT_100, AT_200 -> {
                speed = speed(value == AT_200 ? 200 : 100);
                tell(new LinkState(null, null, null, null, speed));
            }
            case HUFFMAN_ON, HUFFMAN_OFF -> {
                // Only the log needs it.
            }
            case Report.STANDBY -> standby(Mode.STANDBY, "P-MODE standby");
            case Report.STANDBY_LISTENING -> standby(Mode.LISTEN, "P-MODE Listen");
            case SENDING_END -> isNow(Role.ISS);
            case Report.RECEIVING_END -> isNow(Role.IRS);
            case SENDING_FEC, SENDING_FEC_IN_EXAMPLE -> fecSeen();
            default -> {
                rests(Mode.OTHER, "not P-MODE ($807A " + Command.shown(value) + ")");
                if (doing == Doing.NOTHING) {
                    tell(state());
                }
            }
        }
        turnMayHaveChanged();
    }

    private void does(Activity now) {
        activity = now;
        tell(LinkState.of(now));
    }

    private void isNow(Role now) {
        if (role != now) {
            role = now;
            turn++;
        }
        if (doing == Doing.LINKED) {
            turnMayHaveChanged();
            tell(state());
        }
    }

    /** The light for transmitting can say it too, if the report doesn't come. */
    synchronized void fecSeen() {
        if (doing == Doing.FEC) {
            started = true;
            fecSeen = true;
            turnMayHaveChanged();
            notifyAll();
            tell(state());
        }
    }

    private void standby(Mode mode, String name) {
        rests(mode, name);
        if (doing == Doing.NOTHING) {
            tell(state());
        } else if (doing == Doing.FEC) {
            if (fecSeen) {
                over("");
            }
        } else if (started && standbySince == 0) {
            standbySince = now();
        }
    }

    private void rests(Mode mode, String name) {
        resting = mode;
        restingName = name;
    }

    /** @param lit what {@code $807D} says. Another set for each question. */
    synchronized void lights(int lit) {
        boolean unreported = (doing == Doing.NOTHING || doing == Doing.CALLING) && (lit & LINK_LIGHT) != 0;
        boolean shown = (lit & (doing == Doing.FEC ? TRANSMIT_LIGHT : LINK_LIGHT | CALL_LIGHT)) != 0;
        lightSeen |= shown;
        // Between two blocks of an FEC send the light may be off too. So that only counts once it should be over.
        boolean ended = lightSeen && started && !shown && (lit & STANDBY_LIGHT) != 0
                && (doing != Doing.FEC || endingSince != 0);
        if (!unreported && !ended) {
            otherLightSince = 0;
        } else if (otherLightSince == 0) {
            otherLightSince = now();
        } else if (elapsed(otherLightSince) >= LIGHTS_MS) {
            debugLog.info("The lights ($807D) say something else than the reports: " + Command.shown(lit));
            if (unreported) {
                linked("");
            } else {
                over("the modem's standby light is on");
            }
        }
    }

    /** Whatever has to be noticed without a report. Called a few times a second. */
    synchronized void tick() {
        if (standbySince != 0 && elapsed(standbySince) >= REASON_MS) {
            over("the modem is back in standby");
        }
        if (doing == Doing.LINKED && role == null && elapsed(since) >= ROLE_MS) {
            debugLog.info("Which end is sending wasn't reported, so it is taken to be the one that called");
            isNow(calledIt ? Role.ISS : Role.IRS);
        }
    }

    // ---- changes

    private void begin(Doing next, boolean started) {
        doing = next;
        since = now();
        this.started = started;
        role = null;
        activity = null;
        speed = null;
        fecSeen = false;
        standbySince = 0;
        endingSince = 0;
        lightSeen = false;
        otherLightSince = 0;
        lineEnded = false;
        cancelled = false;
        ours = false;
        turn++;
        session++;
        turnMayHaveChanged();
        notifyAll();
    }

    private void over(String detail) {
        Doing was = doing;
        boolean known = cancelled;
        begin(Doing.NOTHING, false);
        if (!telling) {
            return;
        }
        switch (was) {
            case CALLING -> {
                if (!known) {
                    listener.callFailed(detail);
                }
            }
            case LINKED -> listener.linkDown(detail);
            case FEC -> listener.fecEnded();
            case NOTHING -> {
            }
        }
        tell(state());
    }

    private void turnMayHaveChanged() {
        ours = telling && standbySince == 0
                && (doing == Doing.LINKED && role == Role.ISS || doing == Doing.FEC && fecSeen);
    }

    private void tell(LinkState news) {
        if (telling) {
            listener.stateChanged(news);
        }
    }

    private static Speed speed(int baud) {
        return new Speed("P-I " + baud, baud);
    }

    private long now() {
        return clock.getAsLong();
    }

    private long elapsed(long since) {
        return now() - since;
    }
}
