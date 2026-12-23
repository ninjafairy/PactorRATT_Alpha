package com.pactorratt.alpha.modem.pk232;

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
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.util.DebugLog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** One connection to a PK-232. What it can do is in {@link Pk232Modem}. */
final class Pk232ModemDriver implements ModemDriver {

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

    private final DebugLog debugLog;
    private final TncInitializer initializer;
    private final PdBugResults pdBugResults;
    private final Consumer<String> monitorNote;
    private final ExecutorService listenWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pk232-listen");
        t.setDaemon(true);
        return t;
    });

    /** Held for the length of an action, so the steps of two never mix. */
    private final ReentrantLock action = new ReentrantLock(true);
    /** An abort is waiting or running. An action that is partway stops at its next step. */
    private volatile boolean aborting;

    private volatile HostSession session;
    private volatile ModemListener listener;
    /** Set once connected. */
    private volatile Pk232Link link;
    private volatile boolean listenWanted;
    private volatile boolean fecActive;
    /** Of the connected TNC, as in {@link CompatResult#hexFingerprint}. */
    private volatile String fingerprint;
    private volatile FecAbility fec = FEC_WITH_PD_BUG;
    /** Set for the length of {@link #open}. */
    private volatile boolean displayStartup;
    private volatile ModemPrompts prompts;

    Pk232ModemDriver(DriverContext context) {
        debugLog = context.debugLog();
        monitorNote = context.monitorNote();
        pdBugResults = new PdBugResults(context.configDir());
        initializer = new TncInitializer(debugLog, context.comPorts(), context.traffic(),
                signOn -> {
                    if (displayStartup) {
                        prompts.tell("PK-232 Startup Message", signOn);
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
        return host.modem() instanceof Pk232ModemDriver driver && driver.isOpen() ? driver.session : null;
    }

    static String reason(IOException e) {
        return e.getMessage() == null ? "Host I/O failed." : e.getMessage();
    }

    // ---- the connection

    @Override
    public OpenResult open(String callsign, OptionValues options, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException {
        displayStartup = options.get(Pk232Modem.DISPLAY_STARTUP);
        TncInitializer.Setup setup = new TncInitializer.Setup(Pk232Modem.PORT.settings(options), callsign,
                options.get(Pk232Modem.WRAP_COLUMNS), options.get(Pk232Modem.XMIT_ENABLE_ON_LAUNCH));
        this.prompts = prompts;
        this.listener = listener;
        try {
            TncInitializer.InitResult result = initializer.connect(setup);
            session = result.session;
            if (result.outcome == TncInitializer.Outcome.WARN_NEEDS_CONFIRM) {
                if (!confirmUnknownTnc(result.compat)) {
                    return OpenResult.cancelled();
                }
                result = initializer.continueAfterWarn(session, setup, result.compat);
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

    private OpenResult connected(TncInitializer.InitResult result) throws InterruptedException {
        HostSession connected = session;
        link = new Pk232Link(listener, this::linkState, this::restoreListenSoon, debugLog, monitorNote);
        connected.addListener(link::hostEvent);
        String callsign = readCallsign(connected);
        fingerprint = result.compat.hexFingerprint();
        learnFec();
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

    /** {@code ML} query. Empty when it can't be read, which doesn't stop the connect. */
    private String readCallsign(HostSession from) throws InterruptedException {
        try {
            String value = from.sendCommand("ML", COMMAND_TIMEOUT_MS).text();
            if (value.toLowerCase(Locale.ROOT).startsWith("mycall")) {
                value = value.substring("mycall".length()).trim();
            }
            debugLog.info("ML query: " + (value.isEmpty() ? "(empty)" : value));
            return value;
        } catch (IOException e) {
            debugLog.info("ML query failed: " + (e.getMessage() == null ? "failed" : e.getMessage()));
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
        Pk232Link stopping = link;
        link = null;
        if (stopping != null) {
            stopping.stop();
        }
        listenWorker.shutdown();
        HostSession closing = session;
        session = null;
        initializer.abort(closing, programExit);
    }

    /** {@code OP} query. Its reply is the state itself, not an OK. */
    @Override
    public LinkState linkState() throws IOException, InterruptedException {
        return Pk232Link.state(OpmodeParser.decode(open().sendCommand("OP", COMMAND_TIMEOUT_MS).frame));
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
        Pk232Link current = link;
        return fecActive || current != null && current.busy();
    }

    // ---- a call

    @Override
    public void call(String callsign, boolean longPath) throws IOException, InterruptedException {
        begin();
        try {
            // Before the command, so an answer can't come first.
            Pk232Link current = linkOrFail();
            current.calling();
            try {
                command("PG" + (longPath ? "!" : "") + callsign);
            } catch (IOException | InterruptedException e) {
                current.abandoned();
                throw e;
            }
        } finally {
            action.unlock();
        }
    }

    @Override
    public String cancelCall() throws IOException, InterruptedException {
        begin();
        try {
            command("TC");
            command("RC");
            linkOrFail().abandoned();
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
            send(data);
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
            send(data(text, control));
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
            send(data(farewell, CTRL_D));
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
            send(new byte[] {CTRL_Z});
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
    public String sendFec(String text, Fec how) throws IOException, InterruptedException {
        if (!fec.allows(how)) {
            throw new IOException("This TNC can't send FEC as " + how.label() + ".");
        }
        String command = how.equals(NORMAL) ? "PD" : "PD" + how.speed() / 100 + "," + how.times();
        byte[] data = data(text, CTRL_D);
        begin();
        try {
            Pk232Link current = linkOrFail();
            fecActive = true;
            startFec(current, command, data);
        } catch (IOException | InterruptedException | RuntimeException e) {
            fecActive = false;
            restoreListenSoon();
            throw e;
        } finally {
            action.unlock();
        }
        Thread watch = new Thread(this::watchFec, "pk232-fec");
        watch.setDaemon(true);
        watch.start();
        return command + " + " + (data.length - 1) + " char(s) + CTRL-D";
    }

    /** Sends the command, waits until the TNC is ready for text, and sends that, with nothing in between. */
    private void startFec(Pk232Link current, String command, byte[] data) throws IOException, InterruptedException {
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
        PdBug.Stopwatch watch = new PdBug.Stopwatch();
        Consumer<HostEvent> heard = watch::heard;
        timed.addListener(heard);
        try {
            begin();
            try {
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
        } finally {
            timed.removeListener(heard);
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

    /** Polls {@code OP} until the TNC has left FEC. It stays in FEC, idle, for a moment after the text. */
    private void watchFec() {
        long started = System.nanoTime();
        boolean seen = false;
        try {
            while (isOpen()) {
                Mode now = linkState().mode();
                long elapsed = (System.nanoTime() - started) / 1_000_000;
                if (now == Mode.FEC) {
                    seen = true;
                } else if (seen || now == Mode.STANDBY || elapsed >= FEC_START_MS) {
                    break;
                }
                if (elapsed >= FEC_END_MS) {
                    debugLog.info("Still in FEC after " + FEC_END_MS / 1000 + " s; no longer watching");
                    break;
                }
                Thread.sleep(FEC_POLL_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            debugLog.info("FEC watch stopped: " + e.getMessage());
        }
        fecActive = false;
        listener.fecEnded();
        restoreListenSoon();
    }

    // ---- getting out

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
            for (int tries = 1; tries <= ABORT_TRIES; tries++) {
                try {
                    command("TC");
                    Thread.sleep(ABORT_PAUSE_MS);
                    command("RC");
                    Thread.sleep(ABORT_PAUSE_MS);
                    progress.attempted();
                    if (isDown(unwanted)) {
                        Pk232Link current = link;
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
        Pk232Link current = link;
        return current != null && current.linked();
    }

    private boolean isDown(Mode unwanted) throws InterruptedException {
        try {
            Mode now = linkState().mode();
            return now != null && now != unwanted;
        } catch (IOException e) {
            debugLog.info("Abort: mode not read: " + e.getMessage());
            return false;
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
        if (aborting) {
            throw new IOException("stopped by Abort.");
        }
    }

    private HostSession open() throws IOException {
        HostSession open = session;
        if (open == null || !open.isOpen()) {
            throw new IOException("TNC not connected.");
        }
        return open;
    }

    private Pk232Link linkOrFail() throws IOException {
        Pk232Link current = link;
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
    }

    private static IOException refused(String command, HostSession.CommandResponse response) {
        return new IOException(command + " failed, status=0x" + Integer.toHexString(response.statusCode));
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

    /** Written like a line of {@code config.ini}, and waits for the ack like one. */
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
        open().sendHostCommandFireAndForget(mnemonic + typed.get(1).trim());
    }
}
