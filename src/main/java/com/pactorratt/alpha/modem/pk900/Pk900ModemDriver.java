package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OnAirSignal;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.util.DebugLog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** One connection to a PK-900. What it can do is in {@link Pk900Modem}. */
final class Pk900ModemDriver implements ModemDriver {

    static final long COMMAND_TIMEOUT_MS = 2000;
    /** What a tool window says when it has no TNC to ask. */
    static final String NO_SESSION = "No open TNC serial session.";
    private static final int FIRMWARE_NOTICE_SECONDS = 4;
    private static final int IN_TESTING_NOTICE_SECONDS = 5;
    private static final int PD_RESULT_NOTICE_SECONDS = 8;

    /** RECeive character: ends a link or an FEC send once the TNC's buffer is empty. */
    private static final byte CTRL_D = 0x04;
    /** PTOver character: hands the link over once the TNC's buffer is empty. */
    private static final byte CTRL_Z = 0x1A;
    /**
     * Characters the TNC acts on in Pactor text: HEReis, CTRL-C, RECeive, WRU, Morse ID, TIme, CANline and
     * PTOver.
     */
    private static final String ACTS_ON = "\u0002\u0003\u0004\u0005\u0006\u0014\u0018\u001A";

    /** What {@code PD} does without numbers, bug or not. */
    private static final Fec NORMAL = Fec.pactor1(100, 2);
    private static final FecMode NORMAL_MODE = new FecMode("Normal", "Host PD", true, NORMAL);
    /**
     * With the bug, the first number of {@code PD n,x} is taken for both, so only an equal pair does what it
     * says.
     */
    static final FecAbility FEC_WITH_PD_BUG = new FecAbility(List.of(
            new FecMode("Fast", "Host PD1,1", false, Fec.pactor1(100, 1)),
            NORMAL_MODE,
            new FecMode("200 baud", "Host PD2,2", false, Fec.pactor1(200, 2))), List.of());
    private static final FecAbility FEC_WITHOUT_PD_BUG = new FecAbility(List.of(NORMAL_MODE),
            Stream.of(100, 200).flatMap(baud -> IntStream.rangeClosed(1, 5)
                    .mapToObj(times -> Fec.pactor1(baud, times))).toList());

    /**
     * How long to wait for the TNC to report idle once it has accepted an FEC command. It mostly takes 16 to
     * 100 ms, but took 1.06 s once in 280 times. Whatever is sent before that can lose characters, a poll as
     * much as the text ({@code docs/BugsQuirks.md}).
     */
    private static final long FEC_READY_MS = 3000;
    /** How often that wait looks for an abort. */
    private static final long FEC_READY_CHECK_MS = 100;
    private static final long FEC_POLL_MS = 500;
    /** Wait this long for {@code OP} to show FEC, and then for it to end. */
    private static final long FEC_START_MS = 10_000;
    private static final long FEC_END_MS = 300_000;

    /** The PD bug check: from the text to the first Traffic, and from there to Idle, which takes 4 or 12 s. */
    private static final long PD_CHECK_TRAFFIC_MS = 15_000;
    private static final long PD_CHECK_IDLE_MS = 45_000;
    /** How long the TNC may stay in FEC, idle, after that. */
    private static final long PD_CHECK_LEAVE_MS = 10_000;

    private static final int ABORT_TRIES = 10;
    private static final long ABORT_PAUSE_MS = 500;
    /** Of a stop that isn't the user's Abort. A real TNC once needed two to leave FEC. */
    private static final int STOP_TRIES = 4;
    /** How long closing waits for an action to stop at its next step. */
    private static final long CLOSE_WAIT_MS = 3000;
    private static final int LONG_FEC_NOTICE_SECONDS = 60;

    /** How often the TNC is asked what it is doing, whatever it says by itself. */
    private static final long CHECK_MS = 15_000;
    /** After an answer that doesn't fit, or none. */
    private static final long CHECK_AGAIN_MS = 2000;
    /** So many checks in a row without an answer, and the TNC is switched off or unplugged. */
    private static final int UNANSWERED_MOST = 3;
    /**
     * So many checks in a row that find the TNC on the air for no known reason, which takes a minute, and the user hears
     * of it. A TNC that is called says {@code CONNECTED} a second or ten after it is in ARQ, and later on a weak signal.
     */
    private static final int ON_AIR_MOST = 5;
    /** The tones of the recommended modem, 4. */
    private static final int STANDARD_MARK = 2110;
    private static final int STANDARD_SPACE = 2310;

    private final Pk900Modem type;
    private final Path configDir;
    private final DebugLog debugLog;
    private final TncInitializer initializer;
    private final PdBugResults pdBugResults;
    private final Consumer<String> monitorNote;
    private final ExecutorService listenWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pk900-listen");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService checker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "pk900-check");
        t.setDaemon(true);
        return t;
    });

    /** Held for the length of an action, so the steps of two never mix. */
    private final ReentrantLock action = new ReentrantLock(true);
    /** An abort is waiting or running. An action that is partway stops at its next step. */
    private volatile boolean aborting;
    /** The TNC is being let go, so nothing new starts. */
    private volatile boolean closing;

    private volatile HostSession session;
    private volatile ModemListener listener;
    /** As the TNC is set. Known once connected. */
    private volatile OnAirSignal onAir;
    /** Set once connected. */
    private volatile Pk900Link link;
    private volatile boolean listenWanted;
    private volatile boolean fecActive;
    /** Text or a control character went to the TNC for this link, and no {@code TC} since. */
    private volatile boolean gaveText;
    /** The link it was for is over. What the TNC hasn't sent of it, it would send to the next station. */
    private volatile boolean textLeft;
    /** The PD bug check runs, and sends FEC. */
    private volatile boolean timingFec;
    /** The TNC has said something, whatever it was. */
    private volatile boolean heard;
    // Of the status check, and only used by it.
    private Doubt doubt;
    private int unanswered;
    /** How many checks in a row said {@link Doubt#ON_AIR}, with no news of a call or link in between. */
    private int onAirChecks;
    private int newsBefore;
    /** Of the connected TNC, as in {@link CompatResult#hexFingerprint}. */
    private volatile String fingerprint;
    private volatile FecAbility fec = FEC_WITH_PD_BUG;
    /** Set for the length of {@link #open}. */
    private volatile boolean displayStartup;
    private volatile ModemPrompts prompts;

    Pk900ModemDriver(DriverContext context, Pk900Modem type) {
        this.type = type;
        configDir = context.configDir();
        debugLog = context.debugLog();
        monitorNote = context.monitorNote();
        pdBugResults = new PdBugResults(context.configDir());
        initializer = new TncInitializer(debugLog, context.comPorts(), context.traffic(),
                signOn -> {
                    if (displayStartup) {
                        prompts.tell("PK-900 Startup Message", signOn);
                    }
                },
                firmware -> {
                    if (displayStartup) {
                        prompts.notice("TNC Firmware / Hardware", firmware, FIRMWARE_NOTICE_SECONDS);
                    }
                },
                inTesting -> inTestingNotice(prompts, inTesting),
                (title, message) -> prompts.warn(title, message),
                context.configDir());
    }

    /** What a connect shows for firmware that is still in testing. */
    static void inTestingNotice(ModemPrompts prompts, String firmware) {
        prompts.notice("TNC compatibility", firmware + CompatResult.NOTIFY_BUGS_SUFFIX, IN_TESTING_NOTICE_SECONDS);
    }

    /** The open Host session a tool can use, set up or not, or null. */
    static HostSession sessionOf(ToolHost host) {
        return host.modem() instanceof Pk900ModemDriver driver && driver.isOpen() ? driver.session : null;
    }

    /** A tool is about to send this. What it changes is put back at disconnect. */
    static void changing(ToolHost host, String command) {
        if (host.modem() instanceof Pk900ModemDriver driver) {
            driver.changing(command);
        }
    }

    private void changing(String command) {
        TncSettings settings = initializer.settings();
        if (settings != null) {
            settings.suspect(command);
        }
    }

    static String reason(IOException e) {
        return e.getMessage() == null ? "Host I/O failed." : e.getMessage();
    }

    // ---- the connection

    @Override
    public OpenResult open(String callsign, OptionValues options, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException {
        this.listener = listener;
        String own = PactorCall.single(callsign);
        try {
            if (PactorCall.tooLong(own)) {
                prompts.warn("Callsign too long", "The PK-900 takes at most " + PactorCall.MOST + " characters as your "
                        + "callsign for Pactor, and " + own + " has " + own.length() + ".\n"
                        + "Change Local callsign under Settings → Program, then connect again.");
                return OpenResult.cancelled();
            }
            if (callsign != null && !own.equalsIgnoreCase(callsign.strip())) {
                debugLog.info("Callsign " + callsign.strip() + " trimmed to " + own);
                prompts.warn("Callsign trimmed", "The PK-900 only supports Pactor on port 1, and MYPTCALL does not "
                        + "accept the dual-port callsign format.\n"
                        + "Using " + own + " instead of " + callsign.strip() + ".\n\n"
                        + "To stop this message, change Local callsign under Settings → Program.");
            }
            TncInitializer.InitResult result = reach(own, options, prompts, false);
            if (result == null) {
                return OpenResult.cancelled();
            }
            return switch (result.outcome) {
                case SUCCESS -> connected(result);
                case HARD_REFUSE -> OpenResult.refused(result.message);
                default -> OpenResult.failed(result.message);
            };
        } catch (InterruptedException e) {
            close(false);
            throw e;
        }
    }

    /**
     * Opens the port and sets the TNC up.
     *
     * @param onlySettings only read its settings, and change nothing
     * @return null when the user said no to a question
     */
    private TncInitializer.InitResult reach(String callsign, OptionValues options, ModemPrompts prompts,
                                            boolean onlySettings) throws InterruptedException {
        displayStartup = options.get(Pk900Modem.DISPLAY_STARTUP);
        TncInitializer.Setup setup = new TncInitializer.Setup(Pk900Modem.PORT.settings(options), callsign,
                options.get(Pk900Modem.WRAP_COLUMNS), options.get(Pk900Modem.XMIT_ENABLE_ON_LAUNCH), onlySettings);
        this.prompts = prompts;
        TncInitializer.InitResult result = initializer.connect(setup);
        session = result.session;
        if (result.outcome != TncInitializer.Outcome.WARN_NEEDS_CONFIRM) {
            return result;
        }
        return confirmUnknownTnc(result.compat) ? initializer.continueAfterWarn(session, setup, result.compat) : null;
    }

    private OpenResult connected(TncInitializer.InitResult result) throws InterruptedException {
        type.calls(initializer.settings().now().get(Setting.CALL_SECONDS));
        learnOnAir(initializer.settings().now());
        HostSession connected = session;
        link = new Pk900Link(listener, this::linkState, this::linkOver, debugLog, monitorNote);
        connected.addListener(link::hostEvent);
        connected.addListener(event -> heard = true);
        String callsign = readCallsign(connected);
        fingerprint = result.compat.hexFingerprint();
        learnFec();
        checkIn(CHECK_MS);
        return connected.isOpen()
                ? OpenResult.connected(result.firmwareLabel, callsign)
                : OpenResult.failed("The COM port was lost during setup.");
    }

    private boolean confirmUnknownTnc(CompatResult compat) throws InterruptedException {
        String fingerprint = compat.hexFingerprint();
        String label = compat.label();
        String intro = label.isBlank() || label.equalsIgnoreCase("unknown")
                ? ""
                : label + " (fingerprint " + fingerprint + ").";
        return prompts.confirm("TNC compatibility warning", intro, "Unknown TNC fingerprint " + fingerprint,
                "You may continue at your own risk.\n"
                        + "Please email the fingerprint to " + AppConfig.SUPPORT_EMAIL + ".\n"
                        + "Continue connecting?");
    }

    /**
     * The callsign the TNC uses for Pactor. Without a {@code MYPTCALL} that is {@code MYCALL}. Empty when it can't be
     * read, which doesn't stop the connect.
     */
    private String readCallsign(HostSession from) throws InterruptedException {
        String pactor = askCallsign(from, "Mf", Setting.PACTOR_CALLSIGN);
        return pactor.isEmpty() ? Setting.first(askCallsign(from, "ML", Setting.CALLSIGN)) : pactor;
    }

    private String askCallsign(HostSession from, String command, String name) throws InterruptedException {
        try {
            String value = from.sendCommand(command, COMMAND_TIMEOUT_MS).text().strip();
            if (value.regionMatches(true, 0, name, 0, name.length())) {
                value = value.substring(name.length()).strip();
            }
            value = Setting.named(name).saved(value);
            debugLog.info(name + " query: " + (value.isEmpty() ? "(empty)" : value));
            return value;
        } catch (IOException e) {
            debugLog.info(name + " query failed: " + reason(e));
            return "";
        }
    }

    @Override
    public boolean isOpen() {
        HostSession open = session;
        return open != null && open.isOpen();
    }

    @Override
    public void close(boolean programExit) {
        boolean sending = busy();
        Pk900Link stopping = link;
        link = null;
        // First, so that a check that waits for an answer lets go of the action lock.
        checker.shutdownNow();
        if (stopping != null) {
            closing = true;
            stopping.stop();
            leaveAir(sending, programExit);
        }
        listenWorker.shutdown();
        HostSession leaving = session;
        session = null;
        initializer.abort(leaving);
    }

    /**
     * Ends a call, a link or FEC before the TNC is let go, because leaving Host Mode isn't known to.
     *
     * @param sending something is known to be on the air
     */
    private void leaveAir(boolean sending, boolean programExit) {
        if (!isOpen()) {
            return;
        }
        // Set aside, so that this isn't cut short.
        boolean interrupted = Thread.interrupted();
        boolean locked = false;
        try {
            locked = action.tryLock(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            interrupted = true;
        }
        try {
            Stopped stopped = stop(ON_AIR, !sending, () -> false);
            // One that is switched off doesn't answer either, which is no news when nothing was going on.
            if (stopped == Stopped.NO || stopped == Stopped.NO_ANSWER && sending) {
                debugLog.info("The TNC may still be transmitting");
                if (!programExit) {
                    warnLater("The TNC may still be transmitting", "The TNC didn't confirm that it has stopped.\n"
                            + "Look at the radio. If it is still transmitting, switch the TNC off.");
                }
            }
        } finally {
            if (locked) {
                action.unlock();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Doesn't wait until it is read. */
    private void warnLater(String title, String message) {
        ModemPrompts asked = prompts;
        Thread warning = new Thread(() -> {
            try {
                asked.warn(title, message);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "pk900-warning");
        warning.setDaemon(true);
        warning.start();
    }

    // ---- the status check

    /** What doesn't fit between the TNC and the program. */
    private enum Doubt {
        /** The program waits for an answer to a call, and the TNC has stopped calling. */
        CALL_OVER,
        LINK_OVER,
        /** The TNC calls, is linked or sends FEC, and the program knows nothing of it. */
        ON_AIR,
        LISTEN_OFF
    }

    private void checkIn(long ms) {
        try {
            checker.schedule(this::check, ms, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException closed) {
            // Nothing to check any more.
        }
    }

    /**
     * The TNC says each thing once. If that gets lost, or the TNC is switched off, nothing else would show it. So this
     * asks now and then what the TNC is doing, and puts right what the program has wrong.
     */
    private void check() {
        long next = CHECK_AGAIN_MS;
        try {
            // During an action, that asks the TNC itself.
            if (action.tryLock()) {
                try {
                    if (closing || !isOpen()) {
                        return;
                    }
                    next = timingFec ? CHECK_MS : checkNow();
                } finally {
                    action.unlock();
                }
            }
        } catch (InterruptedException closed) {
            Thread.currentThread().interrupt();
            return;
        } catch (IOException | RuntimeException e) {
            debugLog.info("Status check failed: " + e.getMessage());
        }
        checkIn(next);
    }

    /** Caller holds the action lock. @return when to check again, in milliseconds */
    private long checkNow() throws IOException, InterruptedException {
        heard = false;
        monitorNote.accept("status check");
        if (unanswered > 0) {
            // In case the TNC is stuck in the middle of a block.
            heard |= open().probeOggResync(COMMAND_TIMEOUT_MS);
        }
        LinkState found = LinkState.UNKNOWN;
        try {
            found = linkState();
            // The listener can be a moment later.
            heard = true;
        } catch (IOException e) {
            debugLog.info("Status check: " + reason(e));
        }
        if (!heard) {
            if (++unanswered >= UNANSWERED_MOST) {
                stoppedAnswering();
            }
            return CHECK_AGAIN_MS;
        }
        unanswered = 0;
        Doubt before = doubt;
        doubt = doubt(found);
        int news = linkOrFail().news();
        onAirChecks = doubt != Doubt.ON_AIR ? 0 : news == newsBefore ? onAirChecks + 1 : 1;
        newsBefore = news;
        if (doubt == null) {
            return CHECK_MS;
        }
        if (doubt == Doubt.ON_AIR && onAirChecks != ON_AIR_MOST) {
            if (onAirChecks < ON_AIR_MOST) {
                // It may just have changed, and its message is on the way. FEC can take a while to end.
                debugLog.info("Status check: the TNC is in " + found.modeName() + " for no known reason, " + onAirChecks + " of " + ON_AIR_MOST);
            }
            return CHECK_MS;
        }
        if (doubt != Doubt.ON_AIR && doubt != before) {
            // Here too, its message can be on the way.
            return CHECK_AGAIN_MS;
        }
        debugLog.info("Status check: " + doubt + ", the TNC is in " + found.modeName());
        switch (doubt) {
            case CALL_OVER -> linkOrFail().callOver();
            case LINK_OVER -> {
                // The link looks at every answer itself, and ends after two like this.
            }
            case LISTEN_OFF -> applyListen();
            case ON_AIR -> warnLater("The TNC may be transmitting", (found.mode() == Mode.FEC ? "The TNC is sending FEC"
                    : "The TNC is calling or linked") + ", and PactorRATT doesn't know why.\n"
                    + "It may have missed a message from the TNC.\n"
                    + "To stop it, use TNC → Disconnect, and look at the radio until it has stopped.");
        }
        return CHECK_MS;
    }

    /** @return null when all is as the program thinks, or when something else looks after it */
    private Doubt doubt(LinkState found) throws IOException {
        Pk900Link current = linkOrFail();
        if (found.mode() == null || fecActive) {
            // FEC has a watch of its own.
            return null;
        }
        if (current.linked()) {
            return found.mode() == Mode.ARQ ? null : Doubt.LINK_OVER;
        }
        if (current.isCalling()) {
            // A TNC that calls is always phasing.
            return found.mode() != Mode.ARQ ? Doubt.CALL_OVER
                    : found.activity() == null || found.activity() == LinkState.Activity.PHASING ? null : Doubt.ON_AIR;
        }
        return ON_AIR.contains(found.mode()) ? Doubt.ON_AIR
                : listenWanted && found.mode() == Mode.STANDBY ? Doubt.LISTEN_OFF : null;
    }

    /** Ends the connection as if the cable had been pulled. Caller holds the action lock. */
    private void stoppedAnswering() {
        boolean sending = busy();
        // It may still hear, and only the way back is broken.
        boolean mayStillSend = sending && stop(ON_AIR, false, this::mustGiveWay) != Stopped.YES;
        Pk900Link current = link;
        HostSession gone = session;
        if (closing || current == null || gone == null) {
            return;
        }
        debugLog.info("The TNC has stopped answering");
        current.stop();
        gone.close();
        listener.connectionLost("it stopped answering." + (mayStillSend
                ? "\nIt may still be transmitting. Look at the radio, and if it is, switch the TNC off."
                : "\nIs it switched on, and is the cable in?"));
    }

    /** {@code OP} query. Its reply is the state itself, not an OK. */
    @Override
    public LinkState linkState() throws IOException, InterruptedException {
        return Pk900Link.state(OpmodeParser.decode(open().sendCommand("OP", COMMAND_TIMEOUT_MS).frame));
    }

    // ---- listening

    @Override
    public void setListen(boolean on) throws IOException, InterruptedException {
        listenWanted = on;
        begin();
        try {
            if (busy()) {
                return;
            }
            LinkState found = applyListen();
            if (on && found.mode() != Mode.STANDBY && found.mode() != Mode.LISTEN) {
                throw new IOException("The TNC is not in Pactor standby.\nCurrent mode: "
                        + (found.modeName() == null ? "unknown" : found.modeName()));
            }
        } catch (IOException | InterruptedException e) {
            // Or it would come on by itself after the next call.
            listenWanted = false;
            throw e;
        } finally {
            action.unlock();
        }
    }

    /**
     * Puts the TNC in or out of Listen ({@code PN}, {@code Pt}) if it is in the other one. A call from this
     * end and an FEC send both leave it in standby. In any other mode it is left alone. Caller holds the
     * action lock.
     *
     * @return what it was doing before
     */
    private LinkState applyListen() throws IOException, InterruptedException {
        LinkState found = linkState();
        String change = found.mode() == Mode.STANDBY && listenWanted ? "PN"
                : found.mode() == Mode.LISTEN && !listenWanted ? "Pt" : null;
        if (change != null) {
            command(change);
            // For the listener.
            linkState();
        }
        debugLog.info("Listen " + (listenWanted ? "on" : "off") + ", TNC was in " + found.modeName()
                + (change == null ? "" : "; sent " + change));
        return found;
    }

    /** After a call or a link, on the session's reader thread. */
    private void linkOver() {
        if (gaveText) {
            textLeft = true;
        }
        restoreListenSoon();
    }

    /**
     * A real TNC keeps what it hasn't sent when a link ends, says {@code Transmit data remaining}, and sends it to the
     * next station it is linked with, or in the next FEC. So this empties it first. Caller holds the action lock.
     */
    private void dropTextLeft() throws IOException, InterruptedException {
        if (textLeft) {
            command("TC");
            debugLog.info("Emptied the TNC, in case it still had text for the last station");
        }
    }

    private void emptied() {
        gaveText = false;
        textLeft = false;
    }

    /** After a call, a link or an FEC send. Not on the caller's thread, which may be the reader's. */
    private void restoreListenSoon() {
        try {
            listenWorker.execute(this::restoreListen);
        } catch (RejectedExecutionException closed) {
            // Nothing to restore.
        }
    }

    private void restoreListen() {
        try {
            begin();
            try {
                try {
                    dropTextLeft();
                } catch (IOException e) {
                    // The next call, FEC send or text tries again.
                    debugLog.info("The TNC wasn't emptied: " + reason(e));
                }
                if (!busy()) {
                    applyListen();
                }
            } finally {
                action.unlock();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            debugLog.info("Listen not restored: " + e.getMessage());
        }
    }

    private boolean busy() {
        Pk900Link current = link;
        return fecActive || current != null && current.busy();
    }

    // ---- a call

    @Override
    public void call(String callsign, boolean longPath) throws IOException, InterruptedException {
        if (PactorCall.tooLong(callsign)) {
            throw new IOException("The PK-900 can call a callsign of at most " + PactorCall.MOST + " characters, and "
                    + callsign + " has " + callsign.length() + ". Nothing was sent.");
        }
        begin();
        try {
            dropTextLeft();
            // Before the command, so an answer can't come first.
            Pk900Link current = linkOrFail();
            current.calling();
            try {
                command("PG" + (longPath ? "!" : "") + callsign);
            } catch (IOException | InterruptedException e) {
                if (current.linked()) {
                    // Only the answer was lost, and the other station was quick.
                    return;
                }
                if (!stopCall()) {
                    // Still a call, so that it can be cancelled.
                    if (e instanceof IOException failure) {
                        throw new StillSending(mustGiveWay() ? reason(failure)
                                : "The TNC may still be calling. " + reason(failure));
                    }
                    throw e;
                }
                current.abandoned();
                // Stopping it ends Listen too.
                restoreListenSoon();
                throw e;
            }
        } finally {
            action.unlock();
        }
    }

    /**
     * After a call that failed. The TNC may have got the command all the same. Caller holds the action lock.
     *
     * @return false when it may still be calling
     */
    private boolean stopCall() {
        return !isOpen() || stop(EnumSet.of(Mode.ARQ), true, this::mustGiveWay) == Stopped.YES;
    }

    @Override
    public String cancelCall() throws IOException, InterruptedException {
        begin();
        try {
            Pk900Link current = linkOrFail();
            Stopped stopped = stop(EnumSet.of(Mode.ARQ), false, this::mustGiveWay);
            if (stopped != Stopped.YES) {
                throw new IOException(stopped == Stopped.NO ? "The TNC may still be calling."
                        : "The TNC doesn't answer.");
            }
            current.abandoned();
        } finally {
            action.unlock();
        }
        restoreListenSoon();
        return "TC then RC";
    }

    // ---- a link

    @Override
    public String sendText(String text) throws IOException, InterruptedException {
        byte[] data = data(text);
        begin();
        try {
            sendInLink(data);
        } finally {
            action.unlock();
        }
        return data.length + " char(s)";
    }

    @Override
    public String sendThenDisconnect(String text) throws IOException, InterruptedException {
        sendWith(text, CTRL_D);
        return "CTRL-D ($04)";
    }

    @Override
    public String sendThenChangeover(String text) throws IOException, InterruptedException {
        sendWith(text, CTRL_Z);
        return "CTRL-Z ($1A)";
    }

    /** One block, so nothing can come between the text and the control character. */
    private void sendWith(String text, byte control) throws IOException, InterruptedException {
        begin();
        try {
            sendInLink(data(text, control));
        } finally {
            action.unlock();
        }
    }

    /**
     * Only the sending end can disconnect, so as IRS, or while the role isn't known, this takes the link
     * first. If that is refused, nothing else is sent.
     */
    @Override
    public String disconnectNow(String farewell) throws IOException, InterruptedException {
        begin();
        try {
            boolean take = !linkOrFail().sending();
            if (take) {
                command("AG");
            }
            command("TC");
            sendInLink(data(farewell, CTRL_D));
            return (take ? "AG, TC, then " : farewell.isEmpty() ? "TC then " : "TC, then ")
                    + (farewell.isEmpty() ? "" : farewell + " + ") + "CTRL-D ($04)";
        } finally {
            action.unlock();
        }
    }

    @Override
    public String changeoverNow() throws IOException, InterruptedException {
        begin();
        try {
            command("TC");
            sendInLink(new byte[] {CTRL_Z});
        } finally {
            action.unlock();
        }
        return "TC then CTRL-Z ($1A)";
    }

    @Override
    public String seize() throws IOException, InterruptedException {
        begin();
        try {
            command("AG");
        } finally {
            action.unlock();
        }
        return "AG";
    }

    // ---- FEC

    @Override
    public FecAbility fec() {
        return fec;
    }

    @Override
    public OnAirSignal onAir() {
        return onAir;
    }

    /** @param now what the TNC has */
    private void learnOnAir(Map<String, String> now) {
        int mark = number(now, "MARK", STANDARD_MARK);
        int space = number(now, "SPACE", STANDARD_SPACE);
        // The user's own tones, if there are any. Pactor needs them 200 Hz apart.
        boolean own = Math.abs(mark - space) == STANDARD_SPACE - STANDARD_MARK
                && (mark != STANDARD_MARK || space != STANDARD_SPACE);
        int center = own ? (mark + space) / 2 : switch (number(now, Setting.MODEM, 4)) {
            case 5 -> 2338;
            case 6 -> 2550;
            case 7, 9, 11 -> 1700;
            // 1 to 4 and 10
            default -> (STANDARD_MARK + STANDARD_SPACE) / 2;
        };
        onAir = new OnAirSignal(center, 1);
    }

    private static int number(Map<String, String> now, String setting, int standard) {
        String has = Setting.first(now.get(setting));
        return has != null && has.matches("\\d{1,4}") ? Integer.parseInt(has) : standard;
    }

    @Override
    public String sendFec(String text, Fec how) throws IOException, InterruptedException {
        if (!fec.allows(how)) {
            throw new IOException("This TNC can't send FEC as " + how.label() + ".");
        }
        String command = how.equals(NORMAL) ? "PD" : "PD" + how.speed() / 100 + "," + how.times();
        byte[] data = data(text, CTRL_D);
        begin();
        try {
            Pk900Link current = linkOrFail();
            dropTextLeft();
            fecActive = true;
            startFec(current, command, data);
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (stopFec()) {
                fecActive = false;
                restoreListenSoon();
                throw e;
            }
            watchFecSoon();
            if (e instanceof IOException failure) {
                throw new StillSending(mustGiveWay() ? reason(failure)
                        : "The TNC may still be sending. Press Abort. " + reason(failure));
            }
            throw e;
        } finally {
            action.unlock();
        }
        watchFecSoon();
        return command + " + " + (data.length - 1) + " char(s) + CTRL-D";
    }

    /**
     * After an FEC start that failed partway. The end of the text may be missing, and then the TNC stays in FEC and
     * sends idles. Caller holds the action lock.
     *
     * @return false when it may still be sending
     */
    private boolean stopFec() {
        return !isOpen() || stop(EnumSet.of(Mode.FEC), true, this::mustGiveWay) == Stopped.YES;
    }

    private void watchFecSoon() {
        Thread watch = new Thread(this::watchFec, "pk900-fec");
        watch.setDaemon(true);
        watch.start();
    }

    /** Sends the command, waits until the TNC is ready for text, and sends that, with nothing in between. */
    private void startFec(Pk900Link current, String command, byte[] data) throws IOException, InterruptedException {
        open().undisturbed(() -> {
            int idles = current.idles();
            command(command);
            long started = System.nanoTime();
            while (!current.awaitIdle(idles, FEC_READY_CHECK_MS)) {
                stopIfAborting();
                open();
                if (System.nanoTime() - started > FEC_READY_MS * 1_000_000) {
                    debugLog.info("The TNC didn't report idle after " + command + "; sending anyway");
                    break;
                }
            }
            send(data);
        });
    }

    // ---- the PD bug check

    /**
     * Finds out what this TNC's FEC can do: from the last time, or for firmware that is new here, by the check.
     * That runs with XMIT Inhibit on. Whatever goes wrong, FEC keeps the choices that work on every TNC.
     */
    private void learnFec() throws InterruptedException {
        PdBugResults.Result known = pdBugResults.of(fingerprint);
        if (known == PdBugResults.Result.BUG || known == PdBugResults.Result.OK) {
            fec = known == PdBugResults.Result.OK ? FEC_WITHOUT_PD_BUG : FEC_WITH_PD_BUG;
            return;
        }
        try {
            if (known == PdBugResults.Result.CHECKING) {
                debugLog.info("The last PD bug check was cut off; turning XMIT Inhibit off again");
                setTransmitInhibit(false);
                pdBugResults.save(fingerprint, null);
            }
            prompts.tell("New TNC firmware", "PactorRATT hasn't seen this TNC's firmware before (" + fingerprint + "),\n"
                    + "so it will check how the TNC sends FEC. It does this once, and it takes up to 15 seconds.\n\n"
                    + "Transmitting is blocked during the check, but the TNC still makes sound.\n"
                    + "A radio keyed by VOX would transmit. If yours is, turn it off before you click OK.");
            PdBug.Verdict verdict = checkInhibited();
            learned(verdict);
            prompts.notice("TNC firmware checked", switch (verdict) {
                case BUG -> "This TNC ignores the FEC repeat count, as nearly all of them do.\n"
                        + "FEC has three choices: Fast, Normal and 200 baud.";
                case OK -> "This TNC uses the FEC repeat count.\nFEC has two choices: Normal, and Custom to make your own.";
                case UNCLEAR -> "The check gave no clear answer, so FEC has Fast, Normal and 200 baud for now.\n"
                        + "It runs again at the next connect.";
            }, PD_RESULT_NOTICE_SECONDS);
        } catch (IOException e) {
            debugLog.info("PD bug check at connect failed: " + reason(e));
        }
    }

    /** Runs the check with XMIT Inhibit on, and puts that back once the TNC has stopped sending. */
    private PdBug.Verdict checkInhibited() throws IOException, InterruptedException {
        boolean wasInhibited = transmitInhibited();
        if (!wasInhibited) {
            // First, so that the next connect can put it right if the program ends in the middle.
            pdBugResults.save(fingerprint, PdBugResults.Result.CHECKING);
            setTransmitInhibit(true);
        }
        long patience = 0;
        try {
            long ms = timePdCheck(PdBug.text(), step -> {
            });
            patience = PD_CHECK_LEAVE_MS;
            return PdBug.verdict(ms);
        } finally {
            // Also when the user cancels, so that is set aside until this is done.
            boolean cancelled = Thread.interrupted();
            try {
                if (!leaveFec(patience)) {
                    debugLog.info("PD bug check: the TNC is still in FEC, so XMIT Inhibit stays on");
                } else if (!wasInhibited) {
                    setTransmitInhibit(false);
                    pdBugResults.save(fingerprint, null);
                }
            } finally {
                if (cancelled) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    /** Waits for the TNC to leave FEC, and then makes it. @return false if it won't */
    private boolean leaveFec(long patienceMs) throws IOException, InterruptedException {
        long started = System.nanoTime();
        while (!isDown(Mode.FEC)) {
            if (System.nanoTime() - started >= patienceMs * 1_000_000) {
                return abort(AbortWhat.FEC, NO_PROGRESS);
            }
            Thread.sleep(FEC_POLL_MS);
        }
        // Some firmware goes to Listen by itself.
        begin();
        try {
            applyListen();
        } finally {
            action.unlock();
        }
        return true;
    }

    private static final AbortProgress NO_PROGRESS = new AbortProgress() {
        @Override
        public void attempted() {
        }

        @Override
        public void retrying() {
        }
    };

    /**
     * Sends the check's text and times it. Sends no event when it is over, and doesn't turn Listen back on.
     *
     * @param step told what it is doing, on this thread
     * @return how long the TNC was sending, in milliseconds
     */
    long timePdCheck(String text, Consumer<String> step) throws IOException, InterruptedException {
        byte[] data = Arrays.copyOf(text.getBytes(StandardCharsets.US_ASCII), text.length() + 1);
        data[text.length()] = CTRL_D;
        HostSession timed = open();
        String compression = null;
        PdBug.Stopwatch watch = new PdBug.Stopwatch();
        Consumer<HostEvent> heard = watch::heard;
        timed.addListener(heard);
        timingFec = true;
        try {
            begin();
            try {
                compression = withoutCompression();
                startFec(linkOrFail(), PdBug.COMMAND, data);
                watch.start();
            } finally {
                action.unlock();
            }
            step.accept("Waiting for Traffic");
            awaitReport(watch::awaitTraffic, PD_CHECK_TRAFFIC_MS, "The TNC didn't report that it was sending.");
            step.accept("Traffic");
            awaitReport(watch::awaitIdle, PD_CHECK_IDLE_MS, "The TNC didn't report that it was done.");
            debugLog.info("PD bug check: " + PdBug.verdict(watch.millis()) + ", " + watch.millis() + " ms");
            return watch.millis();
        } catch (IOException | InterruptedException | RuntimeException e) {
            action.lock();
            try {
                if (!stopFec() && !mustGiveWay()) {
                    debugLog.info("PD bug check: the TNC may still be sending");
                    if (e instanceof IOException failure) {
                        throw new IOException("The TNC may still be sending. " + reason(failure));
                    }
                }
            } finally {
                action.unlock();
            }
            throw e;
        } finally {
            timingFec = false;
            timed.removeListener(heard);
            compressAgain(compression);
        }
    }

    /**
     * Compression could shorten the check's text, and the times it is judged by are from without.
     *
     * @return what it was, or null when nothing had to change
     */
    private String withoutCompression() throws IOException, InterruptedException {
        TncSettings settings = initializer.settings();
        String was = settings == null ? null : settings.now().get(Setting.COMPRESSION);
        if (was == null || was.equals("0")) {
            return null;
        }
        settings.change(Setting.COMPRESSION, "0");
        return was;
    }

    /** @param was null for nothing to do */
    private void compressAgain(String was) {
        TncSettings settings = initializer.settings();
        if (was == null || settings == null) {
            return;
        }
        // Set aside, so that a cancelled check does this too.
        boolean cancelled = Thread.interrupted();
        action.lock();
        try {
            settings.change(Setting.COMPRESSION, was);
        } catch (IOException e) {
            debugLog.info("Compression is still off after the PD bug check: " + reason(e));
        } catch (InterruptedException e) {
            cancelled = true;
        } finally {
            action.unlock();
            if (cancelled) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @FunctionalInterface
    private interface Report {
        boolean await(long ms) throws InterruptedException;
    }

    /** Also stops when the connection closes. */
    private void awaitReport(Report report, long timeoutMs, String failure) throws IOException, InterruptedException {
        long started = System.nanoTime();
        while (!report.await(FEC_READY_CHECK_MS)) {
            open();
            if (System.nanoTime() - started > timeoutMs * 1_000_000) {
                throw new IOException(failure);
            }
        }
    }

    /** Keeps a clear result for this firmware, and changes what FEC can do to match. */
    void learned(PdBug.Verdict verdict) {
        if (verdict == PdBug.Verdict.UNCLEAR) {
            return;
        }
        boolean works = verdict == PdBug.Verdict.OK;
        try {
            pdBugResults.save(fingerprint, works ? PdBugResults.Result.OK : PdBugResults.Result.BUG);
        } catch (IOException e) {
            debugLog.info("PD bug check result not saved: " + reason(e));
        }
        fec = works ? FEC_WITHOUT_PD_BUG : FEC_WITH_PD_BUG;
        listener.fecChanged();
    }

    /**
     * Polls {@code OP} until the TNC has left FEC. It stays in FEC, idle, for a moment after the text. A poll without an
     * answer says nothing about that, so then it goes on: the program turns Abort off once this ends.
     */
    private void watchFec() {
        long started = System.nanoTime();
        boolean seen = false;
        boolean told = false;
        try {
            while (isOpen()) {
                Mode now = mode();
                long elapsed = (System.nanoTime() - started) / 1_000_000;
                if (now == Mode.FEC) {
                    seen = true;
                } else if (now != null && (seen || now == Mode.STANDBY || elapsed >= FEC_START_MS)) {
                    break;
                }
                if (elapsed >= FEC_END_MS && !told) {
                    told = true;
                    debugLog.info("Still in FEC after " + FEC_END_MS / 1000 + " s");
                    prompts.notice("FEC hasn't ended yet", "This FEC send started " + FEC_END_MS / 60_000
                            + " minutes ago. A long text can take that long.\n"
                            + "If yours can't, stop it with Abort in the FEC window.", LONG_FEC_NOTICE_SECONDS);
                }
                Thread.sleep(FEC_POLL_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        fecActive = false;
        listener.fecEnded();
        restoreListenSoon();
    }

    // ---- getting out

    private static final Set<Mode> ON_AIR = EnumSet.of(Mode.ARQ, Mode.FEC);

    private enum Stopped { YES, NO, NO_ANSWER }

    /**
     * Takes the TNC off the air when it isn't the user's Abort that does. A lost answer doesn't keep the rest from being
     * sent, and only {@code OP} says whether it worked. An interrupt is set aside until it is over. Caller holds the
     * action lock.
     *
     * @param unwanted  the modes to leave
     * @param lookFirst send nothing if it isn't in one of those
     * @param giveWay   true once something else sees to it
     * @return {@link Stopped#NO_ANSWER} when a whole round went unanswered, as from a TNC that is switched off
     */
    private Stopped stop(Set<Mode> unwanted, boolean lookFirst, BooleanSupplier giveWay) {
        boolean interrupted = Thread.interrupted();
        boolean look = lookFirst;
        try {
            for (int tries = 1; tries <= STOP_TRIES && isOpen() && !giveWay.getAsBoolean(); tries++) {
                try {
                    if (look && hasLeft(unwanted, mode())) {
                        return Stopped.YES;
                    }
                    look = false;
                    boolean answered = told("TC");
                    answered |= told("RC");
                    Mode now = mode();
                    if (now == null && !answered) {
                        return Stopped.NO_ANSWER;
                    }
                    if (!hasLeft(unwanted, now)) {
                        Thread.sleep(ABORT_PAUSE_MS);
                        now = mode();
                    }
                    if (hasLeft(unwanted, now)) {
                        return Stopped.YES;
                    }
                    debugLog.info("Stop: still up, or mode unknown (try " + tries + ")");
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            return Stopped.NO;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** @param now null when it isn't known, which is no */
    private static boolean hasLeft(Set<Mode> unwanted, Mode now) {
        return now != null && !unwanted.contains(now);
    }

    /** @return true when the TNC answered, whatever it said */
    private boolean told(String command) throws InterruptedException {
        try {
            HostSession.CommandResponse response = open().sendCommand(command, COMMAND_TIMEOUT_MS);
            if (!response.ok()) {
                debugLog.info("Stop: " + refused(command, response).getMessage());
            } else if (command.equals("TC")) {
                emptied();
            }
            return true;
        } catch (IOException e) {
            debugLog.info("Stop: " + reason(e));
            return false;
        }
    }

    @Override
    public boolean abort(AbortWhat what, AbortProgress progress) throws InterruptedException {
        Mode unwanted = what == AbortWhat.FEC ? Mode.FEC : Mode.ARQ;
        aborting = true;
        action.lockInterruptibly();
        try {
            aborting = false;
            // A link the TNC has already ended needs no commands.
            if (what == AbortWhat.LINK && !linkedNow() && isDown(unwanted)) {
                return true;
            }
            for (int tries = 1; tries <= ABORT_TRIES && !closing; tries++) {
                try {
                    command("TC");
                    Thread.sleep(ABORT_PAUSE_MS);
                    command("RC");
                    Thread.sleep(ABORT_PAUSE_MS);
                    progress.attempted();
                    if (isDown(unwanted)) {
                        Pk900Link current = link;
                        if (current != null) {
                            current.abandoned();
                        }
                        return true;
                    }
                    debugLog.info("Abort: still up, or mode unknown (try " + tries + ")");
                } catch (IOException e) {
                    debugLog.info("Abort failed: " + e.getMessage() + " (try " + tries + ")");
                }
                if (tries < ABORT_TRIES) {
                    progress.retrying();
                }
            }
            return false;
        } finally {
            aborting = false;
            action.unlock();
        }
    }

    private boolean linkedNow() {
        Pk900Link current = link;
        return current != null && current.linked();
    }

    private boolean isDown(Mode unwanted) throws InterruptedException {
        return hasLeft(EnumSet.of(unwanted), mode());
    }

    /** @return null when it isn't known: no answer, or one that can't be made out */
    private Mode mode() throws InterruptedException {
        try {
            return linkState().mode();
        } catch (IOException e) {
            debugLog.info("Mode not read: " + e.getMessage());
            return null;
        }
    }

    // ---- the TNC's own settings

    /** The TNC confirms a change in Host Mode, so it counts at once. */
    @Override
    public boolean setParameter(String key, String value) throws IOException, InterruptedException {
        TncSettings settings = initializer.settings();
        if (settings == null || !Parameters.changeable(key) || !settings.has(key)) {
            return false;
        }
        // Null when it is left to the TNC: then its own goes back.
        String wanted = value == null ? Parameters.usual().get(key) : Setting.named(key).tidy(value);
        begin();
        try {
            if (busy()) {
                return false;
            }
            String has = settings.change(key, wanted);
            learnOnAir(settings.now());
            if (wanted != null && !wanted.equals(Setting.first(has))) {
                throw new IOException("the TNC didn't take it, and has " + has + ".");
            }
            if (key.equals(Setting.CALL_SECONDS)) {
                type.calls(has);
            }
            return true;
        } finally {
            action.unlock();
        }
    }

    /**
     * Only for the TNC's own settings, while the program isn't connected.
     *
     * @return null when the user said no to a question
     */
    SettingsVisit visit(OptionValues options, ModemPrompts prompts) throws IOException, InterruptedException {
        try {
            TncInitializer.InitResult result = reach("", options, prompts, true);
            if (result == null) {
                close(false);
                return null;
            }
            if (result.outcome != TncInitializer.Outcome.SUCCESS) {
                throw new IOException(result.message);
            }
            return new Visit(result.message);
        } catch (IOException | InterruptedException | RuntimeException e) {
            close(false);
            throw e;
        }
    }

    private final class Visit implements SettingsVisit {

        private final String tnc;

        private Visit(String tnc) {
            this.tnc = tnc;
        }

        @Override
        public String modem() {
            return tnc;
        }

        @Override
        public List<Difference> differences(SettingsBackup backup) {
            Map<String, String> now = initializer.settings().now();
            List<Difference> found = new ArrayList<>();
            for (Setting setting : Setting.ALL) {
                String has = now.get(setting.key());
                String before = setting.saved(backup.values().get(setting.key()));
                if (has != null && before != null && !before.equals(has)) {
                    found.add(new Difference(setting.key(), Parameters.name(setting.key()), has, before));
                }
            }
            return found;
        }

        @Override
        public List<Difference> restore(List<Difference> chosen) throws IOException, InterruptedException {
            new Backups(configDir, ModemFolder.NAME).add(tnc, initializer.settings().now());
            List<Difference> failed = new ArrayList<>();
            for (Difference difference : chosen) {
                if (!initializer.settings().keep(difference.key(), difference.backup())) {
                    failed.add(difference);
                }
            }
            return failed;
        }

        @Override
        public void close() {
            Pk900ModemDriver.this.close(false);
        }
    }

    // ---- transmit inhibit and mailbox

    /** {@code XO} query. The TNC keeps XMITOK through a power cycle, so it can't be assumed. */
    @Override
    public boolean transmitInhibited() throws IOException, InterruptedException {
        String value = open().sendCommand("XO", COMMAND_TIMEOUT_MS).text();
        Boolean ok = onOff("XMITOK", value);
        debugLog.info("XO query: " + (value.isEmpty() ? "(empty)" : value)
                + (ok == null ? " (unknown, assuming XMITOK ON)" : ""));
        return Boolean.FALSE.equals(ok);
    }

    @Override
    public void setTransmitInhibit(boolean on) throws IOException, InterruptedException {
        set(on ? "XON" : "XOY", "XMITOK", !on);
    }

    @Override
    public Boolean mailboxOn() throws IOException, InterruptedException {
        Boolean on = onOff("TMAIL", open().sendCommand("TL", COMMAND_TIMEOUT_MS).text());
        debugLog.info("TMail query: " + (on == null ? "(unknown)" : on));
        return on;
    }

    @Override
    public void turnMailboxOff() throws IOException, InterruptedException {
        set("TLN", "TMail", false);
    }

    /** Sends a Y/N setting. The TNC answers with an OK or with the setting as it now is. */
    private void set(String command, String name, boolean wanted) throws IOException, InterruptedException {
        begin();
        try {
            HostSession.CommandResponse response = open().sendCommand(command, COMMAND_TIMEOUT_MS);
            Boolean now = onOff(name, response.text());
            if (!response.ok() && now == null) {
                throw refused(command, response);
            }
            if (now != null && now != wanted) {
                throw new IOException("TNC " + name + " is still " + (now ? "ON" : "OFF") + " after " + command + ".");
            }
            debugLog.info(name + " " + (wanted ? "ON" : "OFF") + " (" + command + ")");
        } finally {
            action.unlock();
        }
    }

    /** {@code Y}, {@code ON}, {@code N} or {@code OFF}, perhaps after the setting's name. Null for the rest. */
    static Boolean onOff(String name, String reply) {
        if (reply == null) {
            return null;
        }
        String value = reply.strip().toUpperCase(Locale.ROOT);
        String prefix = name.toUpperCase(Locale.ROOT);
        if (value.startsWith(prefix)) {
            value = value.substring(prefix.length()).strip();
        }
        return switch (value) {
            case "Y", "ON", "YES" -> Boolean.TRUE;
            case "N", "OFF", "NO" -> Boolean.FALSE;
            default -> null;
        };
    }

    // ---- sending

    /** Takes the action lock. An abort that is waiting goes first. */
    private void begin() throws IOException, InterruptedException {
        action.lockInterruptibly();
        try {
            stopIfAborting();
        } catch (IOException e) {
            action.unlock();
            throw e;
        }
    }

    private void stopIfAborting() throws IOException {
        if (closing) {
            throw new IOException("TNC not connected.");
        }
        if (aborting) {
            throw new IOException("stopped by Abort.");
        }
    }

    /** An abort or the end of the connection stops the TNC itself. */
    private boolean mustGiveWay() {
        return aborting || closing;
    }

    private HostSession open() throws IOException {
        HostSession open = session;
        if (open == null || !open.isOpen()) {
            throw new IOException("TNC not connected.");
        }
        return open;
    }

    private Pk900Link linkOrFail() throws IOException {
        Pk900Link current = link;
        if (current == null) {
            throw new IOException("TNC not connected.");
        }
        return current;
    }

    private void command(String command) throws IOException, InterruptedException {
        stopIfAborting();
        HostSession.CommandResponse response = open().sendCommand(command, COMMAND_TIMEOUT_MS);
        if (!response.ok()) {
            throw refused(command, response);
        }
        if (command.equals("TC")) {
            emptied();
        }
    }

    private static IOException refused(String command, HostSession.CommandResponse response) {
        return new IOException(command + " failed, status=0x" + Integer.toHexString(response.statusCode));
    }

    /** To the other station. Without a link, the TNC would keep it for the next one. Caller holds the action lock. */
    private void sendInLink(byte[] data) throws IOException, InterruptedException {
        if (!linkOrFail().linked()) {
            throw new IOException("The link is over, so nothing was sent.");
        }
        dropTextLeft();
        gaveText = true;
        send(data);
    }

    private void send(byte[] data) throws IOException, InterruptedException {
        stopIfAborting();
        open().sendData(0, data, COMMAND_TIMEOUT_MS);
    }

    /** ASCII with CR line ends, the last line included. Nothing for no text. */
    static byte[] data(String text) {
        StringBuilder out = new StringBuilder();
        text.replace("\r\n", "\n").replace('\r', '\n').chars()
                .filter(c -> ACTS_ON.indexOf(c) < 0)
                .forEach(c -> out.append(c == '\n' ? '\r' : (char) c));
        if (!out.isEmpty() && out.charAt(out.length() - 1) != '\r') {
            out.append('\r');
        }
        return out.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] data(String text, byte control) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(data(text));
        out.write(control);
        return out.toByteArray();
    }

    // ---- commands the user writes

    /** Written like a command in {@code init.ini}, and waits for the ack like one. */
    @Override
    public void macroCommand(String command) throws IOException, InterruptedException {
        HostCommandIni.InitLine line = HostCommandIni.parseCommandLine(command);
        if (line == null || line.invalid()) {
            throw new IOException("Host command needs a 2-character mnemonic.");
        }
        if (line.banned()) {
            throw new IOException(line.mnemonic() + " is not allowed.");
        }
        if (line.extraSpaces()) {
            debugLog.info("Macro host command had extra spaces: " + command);
        }
        begin();
        try {
            changing(line.wire());
            command(line.wire());
        } finally {
            action.unlock();
        }
    }

    /** A mnemonic and its payload, joined without a space. */
    @Override
    public void sendTyped(List<String> typed) throws IOException {
        String mnemonic = typed.get(0).trim();
        if (mnemonic.length() != 2) {
            throw new IOException("Host command must be exactly 2 characters (e.g. HP, MM, AE).");
        }
        changing(mnemonic + typed.get(1).trim());
        open().sendHostCommandFireAndForget(mnemonic + typed.get(1).trim());
    }
}
