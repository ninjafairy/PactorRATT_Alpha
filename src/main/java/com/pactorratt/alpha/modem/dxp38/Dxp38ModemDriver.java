package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.modem.ComPortOptions;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OnAirSignal;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * One connection to a DXP38. What it can do is in {@link Dxp38Modem}.
 *
 * <p>Three threads work for it. One reads the modem, which speaks whenever it wants ({@link SerialLine},
 * {@link LinkTracker}). One sends the text as the modem makes room ({@link TextFeeder}). The third looks after what
 * nobody reports: a modem that is silent, or an end that was missed.
 *
 * <p><b>Settings.</b> The modem can't show most of them, so each connect sets what the driver relies on, and
 * {@link #close} puts back what the modem has after it is switched on. Nothing of it outlasts that.
 */
final class Dxp38ModemDriver implements ModemDriver {

    /** What the modem takes as a callsign (3.2, {@code $8013} and {@code $8019}). */
    private static final Pattern CALLSIGN = Pattern.compile("[A-Z0-9/-]{1,8}");

    private static final int STEP_MS = 50;
    /** The modem answers in a few milliseconds when nothing is in front of the command. */
    private static final long ANSWER_MS = 1_000;
    /** Changing between CLOVER and FSK may take it longer. */
    private static final long MODE_MS = 4_000;
    /** During a link, a few characters of text can be in front of a command. They take a cycle or two. */
    private static final long LINKED_ANSWER_MS = 4_000;
    /** Time for a modem that was just switched on to finish its tests. */
    private static final int PROBES = 6;
    private static final long STOPPED_ANSWERING_MS = 4_000;

    /** {@code $8002} without a fault. The document's list of faults has 0 for the same (2.7). */
    private static final int UNIT_OK = 0x0A;
    private static final int DXP38 = 0x3800;
    private static final int DSP4100 = 0x4100;

    /** Then the modem answers AMTOR calls too, which this program can't do anything with. */
    private static final int ALL_CODES = 7;
    private static final int P_MODE_ONLY = 0;

    private static final long WATCH_MS = 250;
    private static final long QUESTION_MS = 5_000;
    /** A question without an answer, and nothing else heard either. */
    private static final long SILENT_MS = 6_000;
    /** A user who wants to disconnect waits this long for the link before the other way out is taken. */
    private static final long GET_OUT_MS = 6_000;

    private static final long FEC_START_MS = 4_000;
    private static final int ABORT_TRIES = 6;
    /** Of a stop that isn't the user's Abort. */
    private static final int STOP_TRIES = 3;
    private static final long ABORT_CHECK_MS = 3_000;
    /** While disconnecting. The program waits no longer than 6 s for all of it when it ends. */
    private static final long QUIET_ANSWER_MS = 500;

    private final DebugLog debugLog;
    private final DriverContext context;
    private final Dxp38Modem type;

    /** Held for the length of an action, so the steps of two never mix. */
    private final ReentrantLock action = new ReentrantLock(true);
    /** An abort is waiting or running. An action that is partway stops at its next step. */
    private volatile boolean aborting;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean lost = new AtomicBoolean();
    private volatile String whyLost;

    private volatile ModemListener listener;
    private volatile ModemPrompts prompts;
    private volatile SerialLine line;
    private volatile LinkTracker tracker;
    private volatile TextFeeder feeder;
    private volatile Thread watcher;
    /** Asked all the time, to see that the modem is still there and, from its lights, what it is doing. */
    private volatile Command question = Command.LIGHTS;
    /** The modem has said that its firmware runs. Before that, nothing may be sent that could harm it. */
    private volatile boolean running;
    /** Something on the modem is as this driver needs it. */
    private volatile boolean changed;
    /** Connected and set up. */
    private volatile boolean ready;
    private volatile boolean wasReset;
    private volatile Set<Feature> missing = Set.of();
    private volatile String mycall = "";
    /** What the user wants instead of the standard, as the modem has it. Guarded by {@link #action} once connected. */
    private final Map<Setting, String> chosen = new EnumMap<>(Setting.class);
    private volatile OnAirSignal onAir = onAir(Setting.TONES.standard);
    /** The modem didn't turn this off, so {@code +?} in a text would hand the link over, and the user doesn't want that. */
    private volatile boolean overInText;

    private volatile boolean listenWanted;
    /** As the modem has it. Guarded by {@link #action} once connected, like the rest. */
    private volatile boolean listening;
    private volatile boolean inhibited;
    /** Since when the user wants out of the link, or 0. */
    private volatile long leavingSince;

    Dxp38ModemDriver(DriverContext context, Dxp38Modem type) {
        this.context = context;
        this.type = type;
        debugLog = context.debugLog();
    }

    // ---- the connection

    /** After a failure the port stays open, so that a command can be typed to find out more. */
    @Override
    public OpenResult open(String callsign, OptionValues options, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException {
        this.listener = listener;
        this.prompts = prompts;
        try {
            return connect(callsign.strip().toUpperCase(Locale.ROOT), Dxp38Modem.PORT.settings(options), prompts);
        } catch (InterruptedException e) {
            close(false);
            throw e;
        } catch (IOException e) {
            debugLog.info("DXP38 connect failed: " + reason(e));
            if (changed && isOpen()) {
                leaveQuiet(false);
            }
            return OpenResult.failed(reason(e));
        }
    }

    private OpenResult connect(String callsign, PortSettings where, ModemPrompts prompts)
            throws IOException, InterruptedException {
        if (!callsign.isEmpty() && !CALLSIGN.matcher(callsign).matches()) {
            return OpenResult.failed("The DXP38 takes callsigns of up to 8 characters: letters, digits, / and -.\n"
                    + "Change yours (" + callsign + ") under Settings → Program.");
        }
        ByteLink port = context.comPorts().get();
        if (context.traffic() != null) {
            port.addByteListener(context.traffic());
        }
        tracker = new LinkTracker(listener, debugLog);
        line = new SerialLine(port, debugLog, this::heard, this::lost);
        feeder = new TextFeeder(line, tracker, debugLog, this::lost);
        line.open(new PortSettings(where.port(), where.baud(), where.dataBits(), where.stopBits(), where.parity(),
                ComPortOptions.NO_FLOW_CONTROL));
        debugLog.info("The port is open without the computer's own flow control. CTS is "
                + (line.takesText() ? "on" : "off") + "; the driver goes by it itself");

        reach(where);
        String model = identify();
        changed = true;
        List<String> problems = new ArrayList<>();
        InitFile init = new InitFile(context.configDir());
        Map<String, String> wanted = init.read(problems);
        setUp(callsign, wanted, problems);
        if (!problems.isEmpty()) {
            prompts.warn("Modem settings not used", "The DXP38 has its standard settings for these lines of\n"
                    + ModemFolder.in(context.configDir()).resolve(InitFile.FILE_NAME) + ":\n\n" + String.join("\n", problems));
        }
        learnListen(prompts);
        learnCts(where, prompts);
        if (wasReset) {
            throw new IOException("The DXP38 was reset, or switched off and on, while PactorRATT was connecting.\n"
                    + "Connect again.");
        }

        ready = true;
        tracker.start();
        feeder.start();
        Thread thread = new Thread(this::watch, "dxp38-watch");
        thread.setDaemon(true);
        watcher = thread;
        thread.start();
        return OpenResult.connected(model, callsign);
    }

    /**
     * Finds out whether something that speaks E2005 is there. Asks nothing else until it has said that its firmware
     * runs: a modem in its file loader would take any {@code $8000} for the order to erase it (appendix B).
     */
    private void reach(PortSettings where) throws IOException, InterruptedException {
        for (int tries = 1; tries <= PROBES; tries++) {
            Report answer = ask(Command.UNIT_STATUS.bytes(), ANSWER_MS);
            if (answer != null) {
                int fault = answer.value(0);
                if (fault != UNIT_OK && fault != 0) {
                    throw new IOException("The DXP38 on " + where.port() + " answers, but reports a fault in its "
                            + "firmware (" + Command.shown(fault) + ").\nSwitch it off and on. If that doesn't help, "
                            + "load the firmware again with HAL's own program.");
                }
                running = true;
                wasReset = false;
                return;
            }
            if (tries == 1) {
                // Another program may have left half a command in it, or text that it can't send.
                line.clearInput("no answer yet");
            }
        }
        throw new IOException(noAnswer(where));
    }

    private String noAnswer(PortSettings where) {
        if (line.hasHeard()) {
            return "Something answered on " + where.port() + ", but not as a DXP38 does.\n"
                    + "Check the port under Settings → Modem. A DXP38 always uses 9600 baud, 8 data bits, no parity\n"
                    + "and 1 stop bit. If all of that is right, switch it off and on, then connect.";
        }
        return "No answer from a DXP38 on " + where.port() + " at " + where.summary() + ".\n"
                + (line.takesText() ? "Something is connected there. Is it the DXP38? It always uses 9600 8N1.\n"
                        + "If it is, switch it off and on, then connect."
                : "Nothing there seems to be switched on: the CTS line is off.\n"
                        + "Check the modem's power, the cable, and the port under Settings → Modem.");
    }

    /** For the log, which is all that a volunteer sends back. @return the model and its firmware, for the user */
    private String identify() throws IOException, InterruptedException {
        int product = number(Command.PRODUCT);
        int firmware = number(Command.S28_VERSION);
        debugLog.info("The modem: product " + hex(product) + ", S28 " + version(firmware)
                + ", LOD " + version(number(Command.LOD_VERSION)) + ", BOOT " + version(number(Command.BOOT_VERSION))
                + ", hardware " + hex(number(Command.HARDWARE)));
        String model = switch (product) {
            case DXP38, -1 -> "DXP38";
            case DSP4100 -> "DSP4100";
            default -> "HAL modem " + hex(product);
        };
        if (product != DXP38) {
            debugLog.info("That isn't the DXP38's number (3800), but HAL's other modems take the same commands");
        }
        return firmware < 0 ? model : model + " " + version(firmware);
    }

    /** @return -1 when the modem doesn't say */
    private int number(Command question) throws IOException, InterruptedException {
        Report answer = optional("a version", question.bytes(), ANSWER_MS);
        return answer == null ? -1 : answer.value(0) << 8 | answer.value(1);
    }

    private static String hex(int number) {
        return number < 0 ? "unknown" : String.format("%04X", number);
    }

    private static String version(int number) {
        return number < 0 ? "unknown" : (number >> 8) + "." + (number & 0xFF);
    }

    /** What the driver relies on. The modem can't show its settings, so all of them are set, right already or not. */
    private void setUp(String callsign, Map<String, String> wanted, List<String> problems)
            throws IOException, InterruptedException {
        optional("to end what is going on", Command.ABORT.bytes(), ANSWER_MS);
        // P-MODE is an FSK mode, and may be refused in CLOVER ("FSK only", 3.1).
        optional("FSK modes", Command.FSK_MODES.bytes(), MODE_MS);
        needed("P-MODE", Command.STANDBY.bytes(), MODE_MS);
        String tones = wanted.get(Setting.TONES.key);
        if (!setTones(tones == null ? Setting.TONES.standard : tones) && tones != null) {
            problems.add(Setting.TONES.key + " = " + tones + ": the DXP38 didn't take it.");
        }
        // The callsign comes before the settings. If the modem took its letters for commands, those put it right.
        if (callsign.isEmpty()) {
            debugLog.info("No callsign is set, so the modem keeps what it has");
        } else {
            needed("your callsign", Command.MYCALL.bytes(callsign), ANSWER_MS);
            mycall = callsign;
        }
        optional("no copy of what it sends", Command.ECHO_OFF.bytes(), ANSWER_MS);
        optional("no tuning reports", Command.OFFSET_REPORTS_OFF.bytes(), ANSWER_MS);
        optional("drop text when a link ends", Command.CLEAR_ON_DISCONNECT_ON.bytes(), ANSWER_MS);
        if (!wanted.containsKey(Setting.OVER_IN_TEXT.key)) {
            overInText = optional("+? is only text", Command.OVER_IN_TEXT_OFF.bytes(), ANSWER_MS) == null;
        }
        optional("no answer to WRU", Command.WRU_OFF.bytes(), ANSWER_MS);
        optional("no AMTOR calls", Command.CROSS_CODE.bytes(P_MODE_ONLY), ANSWER_MS);
        for (Setting setting : List.of(Setting.FILTER, Setting.MAX_ERRORS)) {
            if (!wanted.containsKey(setting.key)) {
                optional(setting.key, setting.command(setting.standard), ANSWER_MS);
            }
        }
        callsLast(Setting.MAX_ERRORS.standard);
        for (Setting setting : Setting.values()) {
            String value = wanted.get(setting.key);
            if (value != null && setting != Setting.TONES && setting != Setting.CONNECT && !use(setting, value)) {
                problems.add(setting.key + " = " + value + ": the DXP38 didn't take it.");
            }
        }
        if (optional("PTT works", Command.PTT_ON.bytes(), ANSWER_MS) == null) {
            missing = with(Feature.XMIT_INHIBIT);
        }
        // Last, so that no call comes in between.
        String answers = wanted.get(Setting.CONNECT.key);
        if (answers == null) {
            optional("answer calls", Command.CONNECT_ENABLE_ON.bytes(), ANSWER_MS);
        } else if (!use(Setting.CONNECT, answers)) {
            problems.add(Setting.CONNECT.key + " = " + answers + ": the DXP38 didn't take it.");
        }
        if (optional("the lights", Command.LIGHTS.bytes(), ANSWER_MS) == null) {
            question = Command.UNIT_STATUS;
        }
    }

    /**
     * Comes before every other setting. A modem that refuses the command at once may take the words behind it for
     * commands, and {@code $8008} alone is a software reset. So unless it is confirmed, P-MODE is selected again, and
     * what is set after that counts in any case.
     */
    private boolean setTones(String tones) throws IOException, InterruptedException {
        boolean taken = use(Setting.TONES, tones);
        if (!taken) {
            debugLog.info("The modem may have taken the tones for commands, so P-MODE is selected again");
            optional("FSK modes", Command.FSK_MODES.bytes(), MODE_MS);
            needed("P-MODE", Command.STANDBY.bytes(), MODE_MS);
        }
        return taken;
    }

    /** @return false when the modem didn't confirm it */
    private boolean use(Setting setting, String value) throws IOException, InterruptedException {
        boolean taken = optional(setting.key + " " + value, setting.command(value), ANSWER_MS) != null;
        if (setting == Setting.OVER_IN_TEXT) {
            overInText = !taken && value.equals(Setting.OFF);
        }
        if (!taken) {
            return false;
        }
        if (setting == Setting.CONNECT || setting == Setting.OVER_IN_TEXT) {
            // leaveQuiet has its own for these two.
            return true;
        }
        if (value.equals(setting.standard)) {
            chosen.remove(setting);
        } else {
            chosen.put(setting, value);
        }
        if (setting == Setting.MAX_ERRORS) {
            callsLast(value);
        } else if (setting == Setting.TONES) {
            onAir = onAir(value);
        }
        return true;
    }

    /** How often it tries also decides how long a call, or a link that has failed, can take to end. */
    private void callsLast(String tries) {
        type.tries(Integer.parseInt(tries));
        tracker.longestCall(type.noAnswerSeconds() * 1_000L + 10_000);
    }

    private Set<Feature> with(Feature more) {
        Set<Feature> all = EnumSet.of(more);
        all.addAll(missing);
        return all;
    }

    /** HAL's manual of 1999 has Listen. E2005 of 2006 says that it was removed. So this modem has to say. */
    private void learnListen(ModemPrompts prompts) throws IOException, InterruptedException {
        if (optional("Listen", Command.LISTEN_ON.bytes(), ANSWER_MS) == null) {
            missing = with(Feature.LISTEN);
            type.tellNoListen(prompts);
            return;
        }
        // Off again until the program wants it.
        listening = optional("Listen off", Command.LISTEN_OFF.bytes(), ANSWER_MS) == null;
        optional("standby without Listen", Command.STANDBY.bytes(), MODE_MS);
    }

    /** With nothing in its input, the modem has CTS on. If the computer doesn't see that, text goes by the clock. */
    private void learnCts(PortSettings where, ModemPrompts prompts) throws InterruptedException {
        if (!where.flowControl().equals(ComPortOptions.RTS_CTS)) {
            debugLog.info("Flow control isn't set to RTS_CTS, so text goes out slowly, by the clock");
            line.doWithoutCts();
            return;
        }
        if (line.takesText()) {
            return;
        }
        line.clearInput("CTS is off, though the modem answers");
        if (!line.takesText()) {
            debugLog.info("CTS stays off, so text goes out slowly, by the clock");
            line.doWithoutCts();
            prompts.notice("DXP38 cable", "The modem answers, but its CTS line doesn't reach the computer.\n"
                    + "So text goes out slowly. A cable with all nine wires would help.", 10);
        }
    }

    @Override
    public Set<Feature> missing() {
        return missing;
    }

    @Override
    public boolean isOpen() {
        SerialLine open = line;
        return open != null && open.isOpen();
    }

    /** Ends what is on the air and leaves the modem quiet. Takes a moment. */
    @Override
    public void close(boolean programExit) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        // Set aside, so that this isn't cut short too.
        boolean interrupted = Thread.interrupted();
        aborting = true;
        if (tracker != null) {
            tracker.stop();
            feeder.stop();
        }
        try {
            Thread watching = watcher;
            if (watching != null && watching != Thread.currentThread()) {
                watching.join();
            }
            if (changed && isOpen()) {
                action.lock();
                try {
                    aborting = false;
                    leaveQuiet(!programExit);
                } finally {
                    action.unlock();
                }
            }
        } catch (InterruptedException e) {
            interrupted = true;
        } finally {
            if (line != null) {
                line.close();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Ends whatever is on the air, and puts back what a DXP38 has when it is switched on (3.3, 3.4). One thing is kept
     * from that on purpose: it doesn't answer calls, because nobody would be there for them, and it would transmit.
     *
     * @param tell warn the user when it doesn't confirm that it has stopped
     */
    private void leaveQuiet(boolean tell) throws InterruptedException {
        changed = false;
        Map<String, byte[]> last = new LinkedHashMap<>();
        last.put("don't answer calls", Command.CONNECT_ENABLE_OFF.bytes());
        if (listening) {
            last.put("Listen off", Command.LISTEN_OFF.bytes());
            last.put("standby without Listen", Command.STANDBY.bytes());
        }
        last.put("PTT works", Command.PTT_ON.bytes());
        last.put("+? hands the link over", Command.OVER_IN_TEXT_ON.bytes());
        last.put("AMTOR calls", Command.CROSS_CODE.bytes(ALL_CODES));
        last.put("FEC at 100 baud", Command.FEC_SPEED.bytes(0));
        last.put("FEC sent twice", Command.FEC_REPEATS.bytes(2));
        chosen.keySet().forEach(setting ->
                last.put("standard " + setting.key, setting.command(setting.standard)));
        boolean stopped = !tracker.busy() && !line.mayHoldText();
        try {
            if (!stopped) {
                endForGood();
                stopped = true;
            }
            for (Map.Entry<String, byte[]> one : last.entrySet()) {
                if (optional(one.getKey(), one.getValue(), QUIET_ANSWER_MS) == null
                        && line.silentMs() >= QUIET_ANSWER_MS) {
                    throw new IOException("it doesn't answer.");
                }
            }
        } catch (IOException e) {
            debugLog.info("The DXP38 may not be left as it should be: " + reason(e)
                    + " Switching it off and on puts it right");
            if (tell && !stopped) {
                warnStillSending();
            }
        }
    }

    /** Doesn't wait until it is read. */
    private void warnStillSending() {
        ModemPrompts asked = prompts;
        Thread warning = new Thread(() -> {
            try {
                asked.warn("The modem may still be transmitting", "The DXP38 didn't confirm that it has stopped.\n"
                        + "Look at the radio. If it is still transmitting, switch the modem off.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "dxp38-warning");
        warning.setDaemon(true);
        warning.start();
    }

    private void endForGood() throws IOException, InterruptedException {
        for (int tries = 1; tries <= 2; tries++) {
            if (tries > 1 || line.mayHoldText()) {
                line.clearInput("disconnecting");
            }
            if (ask(Command.ABORT.bytes(), QUIET_ANSWER_MS) != null) {
                return;
            }
        }
        throw new IOException("it doesn't answer.");
    }

    /** From any thread, and only the first counts. */
    private void lost(IOException e) {
        if (!lost.compareAndSet(false, true)) {
            return;
        }
        whyLost = reason(e);
        line.close();
        if (ready && !closed.get()) {
            debugLog.info("DXP38 lost: " + whyLost);
            tracker.stop();
            feeder.stop();
            listener.connectionLost(whyLost);
        }
    }

    static String reason(IOException e) {
        return e.getMessage() == null ? "The connection to the modem failed." : e.getMessage();
    }

    // ---- what the modem says

    /** On the reader's thread. */
    private void heard(Report report) {
        if (report.code() == Report.RESET) {
            wasReset = true;
            if (ready) {
                // Every setting is gone with it, the callsign too (3.1, $8009).
                lost(new IOException("The DXP38 was reset, or switched off and on. Connect again."));
            }
        } else if (report.code() == Command.LIGHTS.code) {
            tracker.lights(report.value(0));
        } else {
            tracker.report(report);
        }
    }

    /** Looks after what isn't reported. */
    private void watch() {
        long asked = now();
        try {
            while (!closed.get() && isOpen()) {
                Thread.sleep(WATCH_MS);
                tracker.tick();
                attempt("Between two links", this::tidyIfNeeded);
                attempt("Getting out of the link", this::getOut);
                attempt("Ending what went on too long", this::endOverdue);
                if (now() - asked >= QUESTION_MS && !line.isWaitingFor(question)) {
                    asked = now();
                    line.send(question.bytes());
                }
                // Not by CTS: that is off too when the modem has no power.
                if (isSilent() && !answersWithoutText()) {
                    throw new IOException("The DXP38 stopped answering.");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            lost(e);
        }
    }

    /** For so long that it may be dead. Behind text that can't go out yet, no question gets an answer. */
    private boolean isSilent() {
        return line.silentMs() > (tracker.busy() && line.hasTextLeft() ? type.noAnswerSeconds() * 1_000L + 10_000 : SILENT_MS);
    }

    /**
     * The other end can keep the link for minutes without sending anything, and meanwhile text of this end can be in the
     * modem. So that text goes, and the modem is asked once more.
     */
    private boolean answersWithoutText() throws IOException, InterruptedException {
        if (!line.hasTextLeft()) {
            return false;
        }
        action.lockInterruptibly();
        try {
            if (!isSilent()) {
                // Whoever had the lock was quicker.
                return true;
            }
            line.clearInput("no answer for a long time, and text may be in front of the question");
            return answers();
        } finally {
            action.unlock();
        }
    }

    @FunctionalInterface
    private interface Step {
        void run() throws IOException, InterruptedException;
    }

    /** One that fails is tried again the next time. An abort goes first. */
    private void attempt(String what, Step step) throws InterruptedException {
        try {
            step.run();
        } catch (IOException e) {
            if (!closed.get() && isOpen()) {
                debugLog.info(what + ": " + reason(e));
            }
        }
    }

    /**
     * The answer goes to the tracker by itself. If none comes in time, because text is in front of the question, what
     * the modem last said still counts: it reports each change.
     */
    @Override
    public LinkState linkState() throws IOException, InterruptedException {
        LinkTracker current = connected();
        openLine().send(question.bytes()).isOver(ANSWER_MS);
        return current.tellState();
    }

    // ---- listening

    @Override
    public void setListen(boolean on) throws IOException, InterruptedException {
        if (missing.contains(Feature.LISTEN)) {
            if (on) {
                throw new IOException("The firmware of this DXP38 has no Listen.");
            }
            return;
        }
        listenWanted = on;
        begin();
        try {
            // During a call, a link or FEC, tidyIfNeeded sees to it afterwards.
            if (!connected().busy()) {
                applyListen();
            }
        } catch (IOException | InterruptedException e) {
            listenWanted = false;
            throw e;
        } finally {
            action.unlock();
        }
    }

    /**
     * The modem goes by the last of these commands whenever it is in standby ({@code $8083}, 3.1). Whether that means
     * at once or from the next time standby is selected isn't clear, so that is selected again.
     */
    private void applyListen() throws IOException, InterruptedException {
        boolean on = listenWanted;
        if (on == listening) {
            return;
        }
        if (ask((on ? Command.LISTEN_ON : Command.LISTEN_OFF).bytes(), ANSWER_MS) == null) {
            throw new IOException("The DXP38 didn't answer.");
        }
        listening = on;
        ask(Command.STANDBY.bytes(), MODE_MS);
    }

    // ---- a call

    @Override
    public void call(String callsign, boolean longPath) throws IOException, InterruptedException {
        String to = callsign.strip().toUpperCase(Locale.ROOT);
        if (!CALLSIGN.matcher(to).matches()) {
            throw new IOException("The DXP38 can only call callsigns of up to 8 characters.");
        }
        begin();
        try {
            LinkTracker current = connected();
            if (current.isCalling()) {
                // That call goes on, and it must still be possible to cancel it.
                throw new StillSending("The DXP38 is still busy.");
            }
            if (mycall.isEmpty()) {
                throw new IOException("The DXP38 needs your callsign to call. Set it under Settings → Program, then "
                        + "connect again.");
            }
            awaitIdle(current);
            // Before the command, so an answer can't come first.
            current.calling(to, longPath);
            try {
                confirmed((longPath ? Command.CALL_LONG_PATH : Command.CALL).bytes(to));
            } catch (IOException | InterruptedException e) {
                if (current.linked()) {
                    // It did call, and the other station was quick.
                    return;
                }
                current.didNotStart();
                if (!stopNow()) {
                    current.callGoesOn(to, longPath);
                    if (e instanceof IOException failure) {
                        throw new StillSending(aborting ? reason(failure)
                                : "The DXP38 may still be calling. " + reason(failure));
                    }
                }
                throw e;
            }
        } finally {
            action.unlock();
        }
    }

    /**
     * Takes the modem off the air after something that went wrong. An abort or the end of the connection that is
     * waiting goes first, and does it then. An interrupt is set aside until this is over. Caller holds the action lock.
     *
     * @return false when it may still be transmitting
     */
    private boolean stopNow() {
        boolean interrupted = Thread.interrupted();
        try {
            for (int tries = 1; tries <= STOP_TRIES && isOpen() && !aborting; tries++) {
                try {
                    if (tries > 1 || line.mayHoldText()) {
                        line.clearInput("stopping what failed");
                    }
                    if (ask(Command.ABORT.bytes(), ANSWER_MS) != null && isDown()) {
                        return true;
                    }
                    debugLog.info("Stop: no answer, or still transmitting (try " + tries + ")");
                } catch (IOException e) {
                    debugLog.info("Stop failed: " + reason(e) + " (try " + tries + ")");
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            // Without a connection nobody can stop it, and the program knows about that already.
            return !isOpen();
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public String cancelCall() throws IOException, InterruptedException {
        begin();
        try {
            LinkTracker current = connected();
            current.cancelling();
            String sent = despiteText(Command.ABORT);
            current.abandoned();
            return sent;
        } finally {
            action.unlock();
        }
    }

    // ---- a link

    @Override
    public String sendText(String text) throws IOException, InterruptedException {
        return sendWith(text, null) + " char(s)";
    }

    @Override
    public String sendThenDisconnect(String text) throws IOException, InterruptedException {
        sendWith(text, Command.DISCONNECT);
        return Command.DISCONNECT.toString();
    }

    @Override
    public String sendThenChangeover(String text) throws IOException, InterruptedException {
        sendWith(text, Command.OVER);
        return Command.OVER.toString();
    }

    /** @param then a command for after the text, or null @return how many characters */
    private int sendWith(String text, Command then) throws IOException, InterruptedException {
        byte[] data = characters(text);
        begin();
        try {
            requireLink();
            feeder.add(data, then);
        } finally {
            action.unlock();
        }
        return data.length;
    }

    /**
     * If the modem didn't take {@code $80CC}, a {@code +?} would hand the link over, so it is written another way. Not when
     * the user wants just that.
     */
    private byte[] characters(String text) {
        return TextFeeder.characters(overInText ? text.replace("+?", "+ ?") : text);
    }

    /**
     * What hasn't gone to the modem is dropped. The few characters that have, and the block that is on the air, can't
     * be taken back: the modem has no command for that.
     *
     * <p>As IRS there is a command to end the link at once. With a farewell, this end has to take the link first.
     */
    @Override
    public String disconnectNow(String farewell) throws IOException, InterruptedException {
        byte[] data = characters(farewell);
        begin();
        try {
            LinkTracker current = requireLink();
            feeder.clear();
            leavingSince = now();
            if (current.role() == Role.IRS && farewell.isEmpty()) {
                return despiteText(Command.FORCED_END);
            }
            String taken = current.role() == Role.IRS ? despiteText(Command.FORCED_OVER) + ", then " : "";
            feeder.add(data, Command.DISCONNECT);
            return taken + (farewell.isEmpty() ? "" : farewell + " + ") + Command.DISCONNECT;
        } finally {
            action.unlock();
        }
    }

    /** The user wanted out, but the other end has the link, or has taken it again. Then there is a harder way. */
    private void getOut() throws IOException, InterruptedException {
        long since = leavingSince;
        if (since == 0) {
            return;
        }
        if (!tracker.linked()) {
            leavingSince = 0;
        } else if (tracker.role() == Role.IRS && now() - since > GET_OUT_MS) {
            begin();
            try {
                leavingSince = now();
                feeder.clear();
                debugLog.info("Still linked and receiving, so the link is ended with "
                        + despiteText(Command.FORCED_END));
            } finally {
                action.unlock();
            }
        }
    }

    /** Drops the same as {@link #disconnectNow}. */
    @Override
    public String changeoverNow() throws IOException, InterruptedException {
        begin();
        try {
            if (requireLink().role() == Role.IRS) {
                throw new IOException("the other end has the link already.");
            }
            feeder.clear();
            feeder.add(new byte[0], Command.OVER);
        } finally {
            action.unlock();
        }
        return Command.OVER.toString();
    }

    @Override
    public String seize() throws IOException, InterruptedException {
        begin();
        try {
            if (requireLink().role() == Role.ISS) {
                throw new IOException("this end has the link already.");
            }
            return despiteText(Command.FORCED_OVER);
        } finally {
            action.unlock();
        }
    }

    /**
     * Sends a command that text may be in front of. When the other end took the link, a few characters can be left in
     * the modem's input, and they stay until this end sends again. If the modem doesn't get to the command, the input
     * is cleared, and those characters are lost.
     *
     * @return what was done, for the user
     */
    private String despiteText(Command command) throws IOException, InterruptedException {
        if (ask(command.bytes(), ANSWER_MS) != null) {
            return command.toString();
        }
        line.clearInput("no answer to " + command + ", so text may be in front of it");
        if (ask(command.bytes(), ANSWER_MS) == null) {
            throw new IOException("The DXP38 didn't answer " + command + ".");
        }
        return command + " (a few characters that were waiting in the modem are lost)";
    }

    // ---- FEC

    @Override
    public FecAbility fec() {
        return Dxp38Modem.FEC;
    }

    @Override
    public OnAirSignal onAir() {
        return onAir;
    }

    /** @param tones a value of {@link Setting#TONES} */
    private static OnAirSignal onAir(String tones) {
        return new OnAirSignal((int) Arrays.stream(tones.split(" ")).mapToInt(Integer::parseInt).average().orElseThrow(), 1);
    }

    @Override
    public String sendFec(String text, Fec how) throws IOException, InterruptedException {
        if (!fec().allows(how)) {
            throw new IOException("The DXP38 can't send FEC as " + how.label() + ".");
        }
        byte[] data = characters(text);
        begin();
        try {
            LinkTracker current = connected();
            awaitIdle(current);
            confirmed(Command.FEC_SPEED.bytes(how.speed() == 200 ? 1 : 0));
            confirmed(Command.FEC_REPEATS.bytes(how.times()));
            current.sendingFec(how);
            try {
                confirmed(Command.FEC.bytes());
                awaitFec(current);
                feeder.add(data, Command.DISCONNECT);
            } catch (IOException | InterruptedException | RuntimeException e) {
                current.didNotStart();
                if (!stopNow()) {
                    current.fecGoesOn(how);
                    if (e instanceof IOException failure) {
                        throw new StillSending(aborting ? reason(failure)
                                : "The DXP38 may still be sending. Press Abort. " + reason(failure));
                    }
                }
                throw e;
            }
        } finally {
            action.unlock();
        }
        return Command.FEC + " + " + data.length + " char(s) + " + Command.DISCONNECT;
    }

    private void confirmed(byte[] command) throws IOException, InterruptedException {
        if (ask(command, ANSWER_MS) == null) {
            throw new IOException("The DXP38 didn't answer " + Command.shown(command[1] & 0xFF) + ".");
        }
    }

    /** Text sent too early would be left in the modem's input, and go out with the next link. */
    private void awaitFec(LinkTracker current) throws IOException, InterruptedException {
        for (long until = now() + FEC_START_MS; !current.awaitFec(STEP_MS); ) {
            stopIfAborting();
            openLine();
            if (now() > until) {
                // The report may be missing. The light can't be.
                if (areOn(LinkTracker.TRANSMIT_LIGHT)) {
                    debugLog.info("Sending FEC wasn't reported, but the light for transmitting is on");
                    current.fecSeen();
                    return;
                }
                throw new IOException("The DXP38 didn't start sending FEC.");
            }
        }
    }

    /** @return false too when the modem doesn't say */
    private boolean areOn(int lights) throws IOException, InterruptedException {
        try {
            Report answer = ask(Command.LIGHTS.bytes(), ANSWER_MS);
            return answer != null && (answer.value(0) & lights) != 0;
        } catch (Refused e) {
            return false;
        }
    }

    // ---- between two links

    private void awaitIdle(LinkTracker current) throws IOException, InterruptedException {
        if (current.busy()) {
            throw new IOException("The DXP38 is still busy.");
        }
        tidy();
    }

    private void tidyIfNeeded() throws IOException, InterruptedException {
        if (!tracker.busy() && (line.hasTextLeft() || listenWanted != listening)) {
            begin();
            try {
                if (!tracker.busy()) {
                    tidy();
                }
            } finally {
                action.unlock();
            }
        }
    }

    /** What is left of the last link's text must not go to the next station. And Listen may have changed meanwhile. */
    private void tidy() throws IOException, InterruptedException {
        if (line.hasTextLeft() && !answers()) {
            line.clearInput("text of the last link may still be in it");
        }
        if (!missing.contains(Feature.LISTEN)) {
            applyListen();
        }
    }

    /** Then nothing is in front of a command any more. */
    private boolean answers() throws IOException, InterruptedException {
        try {
            return ask(question.bytes(), ANSWER_MS) != null;
        } catch (Refused e) {
            return true;
        }
    }

    // ---- getting out

    /** Goes past waiting text, here and in the modem. */
    @Override
    public boolean abort(AbortWhat what, AbortProgress progress) throws InterruptedException {
        aborting = true;
        action.lockInterruptibly();
        try {
            aborting = closed.get();
            LinkTracker current = tracker;
            if (!ready || !isOpen()) {
                return false;
            }
            feeder.clear();
            leavingSince = 0;
            for (int tries = 1; tries <= ABORT_TRIES; tries++) {
                try {
                    if (tries > 1 || line.mayHoldText()) {
                        line.clearInput("Abort");
                    }
                    Report answer = ask(Command.ABORT.bytes(), ANSWER_MS);
                    progress.attempted();
                    if (answer != null && isDown()) {
                        current.abandoned();
                        return true;
                    }
                    debugLog.info("Abort: " + (answer == null ? "no answer" : "still transmitting")
                            + " (try " + tries + ")");
                } catch (IOException e) {
                    debugLog.info("Abort failed: " + reason(e) + " (try " + tries + ")");
                    if (!isOpen()) {
                        return false;
                    }
                }
                if (tries < ABORT_TRIES) {
                    progress.retrying();
                }
            }
            return false;
        } finally {
            aborting = closed.get();
            action.unlock();
        }
    }

    /**
     * The modem has confirmed the abort, and its lights have to agree. If it doesn't tell them, the confirmation is
     * enough: "a positive indication that the modem has successfully executed the command" (3).
     */
    private boolean isDown() throws IOException, InterruptedException {
        int onTheAir = LinkTracker.LINK_LIGHT | LinkTracker.CALL_LIGHT | LinkTracker.TRANSMIT_LIGHT;
        for (long until = now() + ABORT_CHECK_MS; areOn(onTheAir); ) {
            if (now() > until) {
                return false;
            }
            Thread.sleep(ABORT_CHECK_MS / 10);
        }
        return true;
    }

    private void endOverdue() throws IOException, InterruptedException {
        if (tracker.overdue()) {
            begin();
            try {
                debugLog.info("This should have ended long ago, so the driver ends it");
                despiteText(Command.ABORT);
                tracker.noEndReported();
            } finally {
                action.unlock();
            }
        }
    }

    // ---- its settings

    /** The modem confirms each, so it counts at once. */
    @Override
    public boolean setParameter(String key, String value) throws IOException, InterruptedException {
        Setting setting = Setting.named(key);
        if (setting == null) {
            return false;
        }
        begin();
        try {
            if (connected().busy()) {
                return false;
            }
            tidy();
            if (!use(setting, value == null ? setting.standard : Setting.tidy(value))) {
                throw new IOException("the DXP38 didn't confirm it.");
            }
            return true;
        } finally {
            action.unlock();
        }
    }

    // ---- transmit inhibit, and the mailbox it doesn't have

    @Override
    public boolean transmitInhibited() {
        return inhibited;
    }

    @Override
    public void setTransmitInhibit(boolean on) throws IOException, InterruptedException {
        begin();
        try {
            connected();
            if (ask((on ? Command.PTT_OFF : Command.PTT_ON).bytes(), LINKED_ANSWER_MS) == null) {
                throw new IOException("The DXP38 didn't confirm it.");
            }
            inhibited = on;
        } finally {
            action.unlock();
        }
    }

    @Override
    public Boolean mailboxOn() {
        return false;
    }

    @Override
    public void turnMailboxOff() {
        // There is none.
    }

    // ---- commands

    /** The modem refused a command (3.5, {@code $807F}). */
    private static final class Refused extends IOException {

        private Refused(int command, int why) {
            super("The DXP38 refused " + Command.shown(command) + ": " + switch (why) {
                case 0x30 -> "it doesn't know that command";
                case 0x31 -> "it doesn't take that value";
                case 0x32 -> "not while it is linked";
                case 0x33 -> "only while it is linked";
                case 0x34 -> "not in this mode";
                case 0x35 -> "not in this code";
                default -> "error " + Command.shown(why);
            } + ".");
        }
    }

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
            throw new IOException(closed.get() ? "The DXP38 is not connected." : "stopped by Abort.");
        }
    }

    private LinkTracker connected() throws IOException {
        openLine();
        if (!ready) {
            throw new IOException("The DXP38 is not connected.");
        }
        return tracker;
    }

    private LinkTracker requireLink() throws IOException {
        LinkTracker current = connected();
        if (!current.linked()) {
            throw new IOException("there is no link.");
        }
        return current;
    }

    private SerialLine openLine() throws IOException {
        SerialLine open = line;
        if (open == null || !open.isOpen()) {
            throw new IOException(whyLost == null ? "The DXP38 is not connected." : whyLost);
        }
        return open;
    }

    /**
     * Sends a command and waits for the modem to repeat it, or to answer the question.
     *
     * @return null when nothing came in time
     * @throws Refused when the modem said no
     */
    private Report ask(byte[] command, long ms) throws IOException, InterruptedException {
        stopIfAborting();
        SerialLine.Sent sent = openLine().send(command);
        for (long until = now() + ms; !sent.isOver(STEP_MS); ) {
            stopIfAborting();
            openLine();
            if (now() > until) {
                return null;
            }
        }
        Report answer = sent.answer();
        if (answer != null && answer.code() == Report.REFUSED) {
            throw new Refused(answer.value(0), answer.value(1));
        }
        return answer;
    }

    /** One that the connection can do without. @param what for the log @return null when it didn't work */
    private Report optional(String what, byte[] command, long ms) throws IOException, InterruptedException {
        String name = Command.shown(command[1] & 0xFF) + " (" + what + ")";
        try {
            Report answer = ask(command, ms);
            if (answer == null) {
                if (line.silentMs() > STOPPED_ANSWERING_MS) {
                    throw new IOException("The DXP38 stopped answering.");
                }
                debugLog.info("No answer to " + name + ". Going on without it");
            }
            return answer;
        } catch (Refused e) {
            debugLog.info(name + ": " + e.getMessage() + " Going on without it");
            return null;
        }
    }

    /** One that nothing works without. A lost byte doesn't decide about that, so it gets a second chance. */
    private void needed(String what, byte[] command, long ms) throws IOException, InterruptedException {
        if (ask(command, ms) == null && ask(command, ms) == null) {
            throw new IOException("The DXP38 didn't answer " + Command.shown(command[1] & 0xFF) + " (" + what + ").");
        }
    }

    /** The answer shows in the Debug Monitor by itself. */
    @Override
    public void sendTyped(List<String> typed) throws IOException {
        SerialLine open = openLine();
        for (byte[] command : TypedCommand.read(typed.getFirst(), running)) {
            open.send(command);
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
