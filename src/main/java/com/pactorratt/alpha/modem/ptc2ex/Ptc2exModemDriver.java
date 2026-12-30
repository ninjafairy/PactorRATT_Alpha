package com.pactorratt.alpha.modem.ptc2ex;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OnAirSignal;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.ptc2ex.CrcPacket.Received;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * One connection to a PTC-IIex. What it can do is in {@link Ptc2exModem}.
 *
 * <p><b>Hostmode.</b> All settings are read, set and checked at the modem's prompt first: what PactorRATT needs
 * ({@link Setting}) and what the user wants ({@link InitFile}). The manual has them only there, and Hostmode never says
 * whether it took one. From then on the modem stays in Hostmode until {@link #close}.
 *
 * <p><b>Settings.</b> At each connect the modem's own are backed up ({@link Backups}). What is changed on the modem is
 * put back at its prompt in {@link #close}, or at the next connect if the program didn't get that far
 * ({@link OwnSettings}). Two things aren't, because the modem never shows them: the FEC repeat count, and that it did
 * Packet and not Pactor.
 */
final class Ptc2exModemDriver implements ModemDriver {

    /** The highest that isn't one of the modem's special ones. */
    private static final int LAST_CHANNEL = 31;
    /** What most programs set, and what the modem starts with. */
    private static final int[] USUAL_CHANNELS = {31, 4};

    private static final long POLL_MS = 100;
    /** How often it is asked for its status when it hasn't said that it changed. It doesn't say so for the Pactor level. */
    private static final long STATUS_MS = 1_000;
    /** What one channel may have to say before the others get their turn. */
    private static final int MOST_NEWS = 20;

    /** From the start command to the status showing FEC. A PTC-II took 0.2 s. */
    private static final long FEC_START_MS = 4_000;
    private static final long FEC_CHECK_MS = 100;

    /** How long something may take to finish before the next can start. After a call or link that is its Morse ID. */
    private static final long FINISH_MS = LinkTracker.MORSE_ID_MS;

    private static final int ABORT_TRIES = 8;
    /** Of a stop that isn't the user's Abort. */
    private static final int STOP_TRIES = 4;
    /** A PTC-II took 1 s to stop. */
    private static final long ABORT_WAIT_MS = 2_500;
    private static final long ABORT_CHECK_MS = 200;

    /** What the modem takes as a callsign: 2 to 8 characters. It cuts off longer ones, which is another station. */
    private static final Pattern CALLSIGN = Pattern.compile("[A-Z0-9/-]{2,8}");

    private final DebugLog debugLog;
    private final Path configDir;
    private final Ptc2exModem type;
    private final DriverContext context;

    /** Held for the length of an action, so the steps of two never mix. */
    private final ReentrantLock action = new ReentrantLock(true);
    /** An abort is waiting or running. An action that is partway stops at its next step. */
    private volatile boolean aborting;
    private final AtomicBoolean closed = new AtomicBoolean();

    private volatile ByteLink port;
    private volatile HostLink host;
    private volatile Terminal terminal;
    private volatile boolean inHostmode;
    /** It can't be reached any more, so there is nothing to put back now. */
    private volatile boolean lost;
    /** The one Pactor is on, or 0 while that isn't known. */
    private volatile int channel;
    private volatile FecAbility fec = Ptc2exModem.FEC_WITHOUT_LICENSE;
    /** As the modem is set. Known once connected. */
    private volatile OnAirSignal onAir;
    /** Set once connected. */
    private volatile LinkTracker tracker;
    /** Set with it. Guarded by {@link #action}. */
    private volatile Changeover changeover;
    private volatile ModemListener listener;
    private volatile ModemPrompts prompts;
    private volatile Thread poller;
    /** What Listen has to be changed to, once the modem has stopped sending. Null when there is nothing to change. */
    private volatile String listenLater;
    /** Guarded by {@link #action} once connected. */
    private final OwnSettings settings;
    /** What the modem has now, as far as is known, by command. Guarded like {@link #settings}. */
    private final Map<String, String> now = new LinkedHashMap<>();
    /**
     * A command that the driver knows nothing of may have changed a setting: one of the user's, or of the station it is
     * linked with. So all have to be looked at afterwards.
     */
    private volatile boolean unseenChanges;

    Ptc2exModemDriver(DriverContext context, Ptc2exModem type) {
        this.context = context;
        this.type = type;
        debugLog = context.debugLog();
        configDir = context.configDir();
        settings = new OwnSettings(configDir);
    }

    // ---- the connection

    @Override
    public OpenResult open(String callsign, OptionValues options, ModemPrompts prompts, ModemListener listener)
            throws InterruptedException {
        this.listener = listener;
        this.prompts = prompts;
        try {
            return connect(callsign.strip().toUpperCase(Locale.ROOT), options, prompts);
        } catch (InterruptedException e) {
            close(false);
            throw e;
        } catch (IOException e) {
            debugLog.info("PTC-IIex connect failed: " + reason(e));
            close(false);
            return OpenResult.failed(reason(e));
        }
    }

    private OpenResult connect(String callsign, OptionValues options, ModemPrompts prompts)
            throws IOException, InterruptedException {
        if (!callsign.isEmpty() && !CALLSIGN.matcher(callsign).matches()) {
            return OpenResult.failed("The PTC-IIex takes callsigns of 2 to 8 characters: letters, digits, / and -.\n"
                    + "Change yours (" + callsign + ") under Settings → Program.");
        }
        ModemSettings shown = reach(options, prompts);
        if (shown == null) {
            close(false);
            return OpenResult.cancelled();
        }
        new Backups(configDir, shown.folder()).add(shown.about(settings.own(Setting.CALLSIGN.command)), settings.all());
        Set<String> left = settings.changes().keySet();
        // Open anyway while connected.
        left.remove(Setting.LOCK.command);
        left.remove(Setting.LISTEN.command);
        if (!left.isEmpty()) {
            // All of it, before anything is changed again: the file has room for one change of each setting.
            debugLog.info("Not put back last time: " + String.join(", ", left) + ". Done now.");
            Map<String, String> back = settings.all();
            back.remove(Setting.LISTEN.command);
            loadBack(back);
        }
        List<String> problems = new ArrayList<>();
        Map<String, String> init = type.initFile(configDir).read(problems);
        type.connectedTo(settings.all());
        setWanted(needed(callsign, options, shown.licensed()), init, problems);
        type.calls(now.get(ModemSettings.TIMEOUT));
        noteTones();
        if (!problems.isEmpty()) {
            prompts.warn("Modem settings not used", "The PTC-IIex keeps its own settings for these. Those you wrote are in\n"
                    + ModemFolder.in(configDir).resolve(InitFile.FILE_NAME) + ".\n\n" + String.join("\n", problems));
        }

        terminal.enterHostmode();
        inHostmode = true;
        if (!host.answers()) {
            throw new IOException("The PTC-IIex didn't go into Hostmode.");
        }
        channel = findPactorChannel(shown.hostChannel());
        if (shown.isOurs()) {
            switchToPactor();
        }
        fec = shown.licensed() ? Ptc2exModem.FEC_WITH_LICENSE : Ptc2exModem.FEC_WITHOUT_LICENSE;
        String mycall = command("I").strip();
        if (!callsign.isEmpty() && !callsign.equalsIgnoreCase(mycall)) {
            prompts.warn("Callsign not set", "The PTC-IIex didn't take your callsign, " + callsign + ".\n"
                    + "On the air it would use " + mycall + ".");
        }

        learnOnAir();
        tracker = new LinkTracker(listener, debugLog);
        changeover = new Changeover(host, channel, tracker, this::sendsByItself, debugLog);
        Thread thread = new Thread(this::poll, "ptc2ex-poll");
        thread.setDaemon(true);
        poller = thread;
        thread.start();
        return OpenResult.connected((shown.model() == null ? "PTC-IIex" : shown.model()) + " " + shown.firmware(), mycall);
    }

    /**
     * Gets to the modem's prompt and reads its settings. Only switches off what is in the way of that.
     *
     * @return null when the user said no to a question
     */
    private ModemSettings reach(OptionValues options, ModemPrompts prompts) throws IOException, InterruptedException {
        ByteLink opened = context.comPorts().get();
        port = opened;
        if (context.traffic() != null) {
            opened.addByteListener(context.traffic());
        }
        PortSettings where = Ptc2exModem.PORT.settings(options);
        opened.open(where);
        terminal = new Terminal(opened, debugLog);
        host = new HostLink(opened, debugLog);
        reachPrompt(where);
        stopListening();
        unlock();

        ModemSettings shown = ModemSettings.read(terminal, debugLog);
        if (shown.model() != null && ModemSettings.OTHER_DRIVERS.containsKey(shown.model())) {
            throw new IOException("This is a " + shown.model() + ". Pick " + ModemSettings.OTHER_DRIVERS.get(shown.model())
                    + " under Settings → Modem, then connect.");
        }
        if (!shown.isOurs() && !confirmModel(prompts, shown.model())) {
            return null;
        }
        now.putAll(shown.values());
        settings.take(shown.values());
        return shown;
    }

    /**
     * At the prompt. With {@code LISTEN} on, as in a new modem, what it hears of others gets into its answers there, and a
     * number in that can look like a setting's value (seen on 2026-12-30). So it is off until all are back.
     * The lock doesn't block this one (manual, 6.51).
     */
    private void stopListening() throws IOException, InterruptedException {
        String listen = Setting.LISTEN.command;
        String has = ModemSettings.now(terminal, listen);
        if (has != null && !has.equals("0")) {
            debugLog.info("Listen is off until the modem has its own settings again");
            settings.early(listen, has, "0");
            setAtPrompt(listen, "0");
        }
    }

    /**
     * At the prompt. A locked modem doesn't even show its settings, so it has to be open to read them. Its lock is one
     * of the settings to put back.
     */
    private void unlock() throws IOException, InterruptedException {
        String lock = Setting.LOCK.command;
        if (!"1".equals(ModemSettings.now(terminal, lock))) {
            return;
        }
        debugLog.info("The modem is locked. Opening it, because it shows no settings like this.");
        if (settings.taken()) {
            settings.change(lock, "0");
            settings.save();
        } else {
            settings.early(lock, "1", "0");
        }
        setAtPrompt(lock, "0");
    }

    /** Whatever mode it is in, except in the middle of something in terminal mode, which isn't ours to end. */
    private void reachPrompt(PortSettings where) throws IOException, InterruptedException {
        Terminal.Found found = terminal.knock();
        if (found == Terminal.Found.SILENT && host.answers()) {
            debugLog.info("The modem is in Hostmode already. Leaving it to read the settings.");
            inHostmode = true;
            channel = findPactorChannel(USUAL_CHANNELS[0]);
            stopTransmitting();
            // From Packet, it might come back to that menu's prompt. Another model could take PT for its P, for Packet.
            if (host.command(channel, "V").text().contains(ModemFolder.NAME)) {
                switchToPactor();
            }
            leaveHostmode();
            return;
        }
        if (found == Terminal.Found.BUSY) {
            throw new IOException("The PTC-IIex is in a call, a link or a transmission that PactorRATT didn't start.\n"
                    + "Wait until it ends, or switch the modem off and on again, then connect.");
        }
        if (found != Terminal.Found.PROMPT) {
            throw new IOException(found == Terminal.Found.SILENT
                    // The first try can have switched it on (manual, 6.67), and it can be set to one speed (6.86).
                    ? "No answer from a PTC-IIex on " + where.port() + " at " + where.summary() + ".\n"
                    + "Check that it is on, and connect once more. If that doesn't help, switch it off and on again.\n"
                    + "It can also be set to another speed than the one under Settings → Modem."
                    : "Something answered on " + where.port() + ", but not with the PTC-IIex's prompt (cmd:).\n"
                    + "Check the modem and the port under Settings → Modem. If they are right, the PTC-IIex may be\n"
                    + "in another mode or menu: switch it off and on again, then connect.");
        }
    }

    private static boolean confirmModel(ModemPrompts prompts, String model) throws InterruptedException {
        return prompts.confirm("Another modem", model == null
                        ? "This modem doesn't say which SCS modem it is." : "This is an SCS " + model + ".", "",
                "This driver is for the PTC-IIex. Others may work much the same.\n"
                        + "Continue connecting at your own risk?");
    }

    /**
     * Only the Pactor channel answers {@code %T}. The manual doesn't say so, but a PTC-II and a PTC-IIe do that.
     *
     * @param expected asked first, and used when none answers; or -1
     */
    private int findPactorChannel(int expected) throws IOException, InterruptedException {
        int[] order = Stream.of(IntStream.of(expected), IntStream.of(USUAL_CHANNELS), IntStream.rangeClosed(1, LAST_CHANNEL))
                .flatMapToInt(channels -> channels).filter(asked -> asked >= 1 && asked <= LAST_CHANNEL).distinct().toArray();
        for (int asked : order) {
            if (host.command(asked, "%T").code() == CrcPacket.ANSWER) {
                debugLog.info("Pactor is on channel " + asked);
                return asked;
            }
        }
        if (expected < 1 || expected > LAST_CHANNEL) {
            throw new IOException("The PTC-IIex has no Pactor channel in Hostmode.\n"
                    + "Switch it off and on again, then connect.");
        }
        debugLog.info("No channel answers %T, as only Pactor's should. Using channel " + expected);
        return expected;
    }

    /**
     * Its one DSP does either Pactor or Packet (manual, 5.5). If another program left it in Packet, it takes no Pactor
     * calls until it is told this (10.4.15). In Pactor already, this should change nothing. It is ignored during a
     * Packet link. The manual doesn't say what the modem answers, so connecting goes on whatever that is, or without.
     */
    private void switchToPactor() throws IOException, InterruptedException {
        String sent = "Sent PT, so that it does Pactor and not Packet. ";
        try {
            Received reply = host.command(channel, "PT");
            debugLog.info(sent + "Answered with code " + reply.code()
                    + (reply.data().length == 0 ? "" : ": " + reply.text()));
        } catch (IOException e) {
            debugLog.info(sent + reason(e));
            if (!host.answers()) {
                throw e;
            }
        }
    }

    /** For whoever reads the log and wonders why no link gets to Pactor-III. */
    private void noteTones() {
        String tones = now.get(ModemSettings.TONES);
        if ("3".equals(now.get(Setting.HIGHEST_LEVEL.command)) && tones != null && Integer.parseInt(tones) < 3) {
            debugLog.info("TONES is " + tones + ". No link goes to Pactor-III unless it is 3, 4 or 5 (manual, 6.96).");
        }
    }

    @Override
    public boolean isOpen() {
        ByteLink open = port;
        return open != null && !lost && open.isOpen();
    }

    /** Ends what is on the air, leaves Hostmode and puts the settings back. Takes a second or two. */
    @Override
    public void close(boolean programExit) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        LinkTracker stopping = tracker;
        if (stopping != null) {
            stopping.stop();
        }
        // Set aside, so that this isn't cut short too.
        boolean interrupted = Thread.interrupted();
        aborting = true;
        try {
            Thread polling = poller;
            if (polling != null && polling != Thread.currentThread()) {
                polling.join();
            }
            if (isOpen() && (inHostmode || !settings.changes().isEmpty())) {
                action.lock();
                try {
                    putBack();
                } finally {
                    action.unlock();
                }
            }
        } catch (IOException e) {
            debugLog.info("The PTC-IIex's settings weren't all put back; the next connect will: " + reason(e));
            if (stopping != null && !programExit && host.known() != null && host.known().busy()) {
                warnStillSending();
            }
        } catch (InterruptedException e) {
            interrupted = true;
        } finally {
            ByteLink closing = port;
            if (closing != null) {
                closing.close();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Doesn't wait until it is read. */
    private void warnStillSending() {
        ModemPrompts asked = prompts;
        Thread warning = new Thread(() -> {
            try {
                asked.warn("The modem may still be transmitting", "The PTC-IIex didn't confirm that it has stopped.\n"
                        + "Look at the radio. If it is still transmitting, switch the modem off.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "ptc2ex-warning");
        warning.setDaemon(true);
        warning.start();
    }

    private void lost(IOException e) {
        lost = true;
        boolean restarted = hasRestarted();
        ByteLink closing = port;
        if (closing != null) {
            closing.close();
        }
        if (!closed.get()) {
            debugLog.info("PTC-IIex lost: " + reason(e) + (restarted ? " It has restarted." : ""));
            listener.connectionLost(restarted ? "the PTC-IIex has restarted."
                    + (takesCommands() ? "\nThe station you were linked with may have done that." : "") + "\nConnect again."
                    : reason(e));
        }
    }

    /**
     * One that doesn't answer in Hostmode any more can be at its prompt again: it was without power for a moment, or the
     * station it was linked with has told it to restart. That one can when {@link Setting#REMOTE} or
     * {@link Setting#DIRECT_BOX} is on.
     */
    private boolean hasRestarted() {
        try {
            return !closed.get() && terminal.knock() == Terminal.Found.PROMPT;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static String reason(IOException e) {
        return e.getMessage() == null ? "The connection to the modem failed." : e.getMessage();
    }

    // ---- settings

    /** What PactorRATT needs, or the user has set as an option. */
    private static Map<Setting, String> needed(String callsign, OptionValues options, boolean licensed) {
        Map<Setting, String> needed = new EnumMap<>(Setting.class);
        needed.put(Setting.LOCK, "0");
        needed.put(Setting.LISTEN, "0");
        if (!callsign.isEmpty()) {
            needed.put(Setting.CALLSIGN, callsign);
        }
        int level = Ptc2exModem.LEVELS.indexOf(options.get(Ptc2exModem.HIGHEST_LEVEL)) + 1;
        // Without a license, each Pactor-III link would use up a trial link.
        needed.put(Setting.HIGHEST_LEVEL, String.valueOf(licensed ? level : Math.min(level, 2)));
        if (options.get(Ptc2exModem.PSK_LEVEL) != null) {
            needed.put(Setting.PSK_LEVEL, String.valueOf(options.get(Ptc2exModem.PSK_LEVEL)));
        }
        if (options.get(Ptc2exModem.FSK_LEVEL) != null) {
            needed.put(Setting.FSK_LEVEL, String.valueOf(options.get(Ptc2exModem.FSK_LEVEL)));
        }
        needed.put(Setting.DIRECT_BOX, "0");
        needed.put(Setting.REMOTE, "0");
        needed.put(Setting.CONNECT_TEXT, "0");
        needed.put(Setting.CHANGEOVER_ON_EMPTY_LINE, "0");
        needed.put(Setting.AUTO_CHANGEOVER, "0");
        needed.put(Setting.STATUS_NEWS, "2");
        return needed;
    }

    /**
     * At the prompt. Leaves alone what is right already, and what the modem doesn't show: that couldn't be put back.
     *
     * @param init     what the user wants instead of the modem's own
     * @param problems gets a line for the user about each that the modem doesn't have now
     */
    private void setWanted(Map<Setting, String> needed, Map<String, String> init, List<String> problems)
            throws IOException, InterruptedException {
        Map<String, String> wanted = new LinkedHashMap<>();
        needed.forEach((setting, value) -> wanted.put(setting.command, value));
        settings.all().forEach((name, own) -> {
            String usual = Parameters.usual(name, own);
            if (!usual.equals(own)) {
                wanted.put(name, usual);
            }
        });
        wanted.putAll(init);
        wanted.entrySet().removeIf(want -> {
            boolean unknown = settings.own(want.getKey()) == null;
            if (unknown) {
                problems.add(want.getKey() + " = " + want.getValue()
                        + ": the PTC-IIex doesn't show what it has, so it isn't changed.");
            }
            return unknown;
        });
        wanted.forEach(settings::change);
        // First, so that the next connect can put them back if the program ends in the middle.
        settings.save();
        for (Map.Entry<String, String> want : wanted.entrySet()) {
            String name = want.getKey();
            if (!want.getValue().equals(now.get(name)) && !setAtPrompt(name, want.getValue())) {
                String has = now.get(name);
                String problem = name + " = " + want.getValue() + (has == null ? ": the PTC-IIex may not have taken it."
                        : ": the PTC-IIex didn't take it, and has " + has + ".");
                boolean isNeeded = needed.keySet().stream().anyMatch(setting -> setting.command.equals(name));
                if (!isNeeded && !init.containsKey(name) && Parameters.usual(name, null) != null) {
                    // Not the user's wish. An older firmware may not have it.
                    debugLog.info(problem);
                } else {
                    problems.add(problem);
                }
                if (has != null) {
                    settings.change(name, has);
                }
            }
        }
        settings.save();
        unseenChanges |= takesCommands();
    }

    /** From the station it is linked with. */
    private boolean takesCommands() {
        return Stream.of(Setting.REMOTE, Setting.DIRECT_BOX).map(setting -> now.get(setting.command))
                .anyMatch(has -> has != null && !has.equals("0"));
    }

    /** @return true when the modem has it now. When its answer isn't understood, {@link #now} has nothing for it. */
    private boolean setAtPrompt(String name, String value) throws IOException, InterruptedException {
        terminal.ask(name + " " + value);
        String got = ModemSettings.now(terminal, name);
        if (got == null) {
            now.remove(name);
        } else {
            now.put(name, got);
        }
        debugLog.info("Set " + name + " to " + told(name, value) + (value.equals(got) ? ", and it has that"
                : got == null ? ", but the answer isn't understood" : ", but it has " + told(name, got)));
        return value.equals(got);
    }

    /** Caller holds the action lock. */
    private void putBack() throws IOException, InterruptedException {
        boolean wasInHostmode = inHostmode;
        if (inHostmode) {
            if (channel == 0) {
                // Cancelled right after it went into Hostmode.
                channel = findPactorChannel(USUAL_CHANNELS[0]);
            }
            stopTransmitting();
            if (unseenChanges || "1".equals(now.get(Setting.LISTEN.command))) {
                // Or what it hears would get into its answers at the prompt.
                noteListen("0");
                host.command(channel, "%L 0");
            }
            leaveHostmode();
        } else if (terminal.knock() != Terminal.Found.PROMPT) {
            // Cancelled while they were being set. What is typed next must not be added to half a command.
            throw new IOException("The PTC-IIex isn't at its prompt.");
        }
        if (settings.all().isEmpty()) {
            // Not read yet, so nothing was changed either. What a crash left behind is still for the next connect.
            return;
        }
        if (unseenChanges || isLocked()) {
            // They may have locked it.
            unlock();
        }
        if (unseenChanges) {
            // What has changed isn't known, so this looks at everything.
            now.clear();
            now.putAll(ModemSettings.read(terminal, debugLog).values());
        } else {
            for (String name : settings.changes().keySet()) {
                now.put(name, ModemSettings.now(terminal, name));
            }
        }
        if (wasInHostmode) {
            settings.changes().forEach((name, change) -> debugLog.info("After Hostmode, " + name + " is "
                    + told(name, now.get(name)) + (change.ours().equals(now.get(name)) ? ", as it was set"
                    : ", but was set to " + told(name, change.ours()))));
        }
        loadBack(settings.all());
    }

    /**
     * At the prompt: gives the modem back what isn't as it was. The file goes once all is back, and otherwise stays
     * for the next connect.
     */
    private void loadBack(Map<String, String> own) throws IOException, InterruptedException {
        Map<String, String> order = new LinkedHashMap<>(own);
        order.keySet().removeAll(ModemSettings.ONLY_SHOWN);
        // What it hears once it listens could get into the answers, so that is nearly last.
        String listen = order.remove(Setting.LISTEN.command);
        // The lock blocks changes to the others, so it is last, and open until then.
        String lock = order.remove(Setting.LOCK.command);
        if (listen != null) {
            order.put(Setting.LISTEN.command, listen);
        }
        boolean any = order.entrySet().stream().anyMatch(back -> !back.getValue().equals(now.get(back.getKey())));
        if (any && isLocked()) {
            setAtPrompt(Setting.LOCK.command, "0");
        }
        if (lock != null) {
            order.put(Setting.LOCK.command, lock);
        }
        for (Map.Entry<String, String> back : order.entrySet()) {
            String name = back.getKey();
            if (!back.getValue().equals(now.get(name)) && !setAtPrompt(name, back.getValue())) {
                debugLog.info(name + " is " + told(name, now.get(name)) + " and should be " + told(name, back.getValue()));
            } else {
                settings.change(name, back.getValue());
            }
        }
        settings.save();
    }

    /** Then it takes no changes. */
    private boolean isLocked() {
        return "1".equals(now.get(Setting.LOCK.command));
    }

    /** For the debug log. The connect text can be personal. */
    private static String told(String name, String value) {
        return name.equals(ModemSettings.CONNECT_TEXT) ? "another text" : value;
    }

    /** The user's change while connected. See {@link Parameters#atOnce}. */
    @Override
    public boolean setParameter(String key, String value) throws IOException, InterruptedException {
        if (!Parameters.atOnce(key) || settings.own(key) == null) {
            return false;
        }
        String wanted = value == null ? Parameters.usual(key, settings.own(key)) : Parameters.tidy(key, value);
        begin();
        try {
            if (connected().busy() || host.status().busy()) {
                return false;
            }
            settings.change(key, wanted);
            settings.save();
            command("#" + key + " " + wanted);
            now.put(key, wanted);
            unseenChanges |= takesCommands();
            learnOnAir();
            if (key.equals(ModemSettings.TIMEOUT)) {
                type.calls(wanted);
            }
            return true;
        } finally {
            action.unlock();
        }
    }

    // ---- only the settings, without connecting

    /**
     * Stays at the modem's prompt, to change its own settings.
     *
     * @return null when the user said no to a question
     */
    SettingsVisit visit(OptionValues options, ModemPrompts prompts) throws IOException, InterruptedException {
        try {
            ModemSettings shown = reach(options, prompts);
            if (shown == null) {
                close(false);
                return null;
            }
            if (!shown.isOurs()) {
                throw new IOException("A backup is only for the same kind of modem. This is "
                        + (shown.model() == null ? "another one" : "a " + shown.model()) + ", not a PTC-IIex.");
            }
            // What a crash left behind goes back first, so that the modem's own settings are compared.
            loadBack(settings.all());
            return new Visit(shown.about(now.get(Setting.CALLSIGN.command)));
        } catch (IOException | InterruptedException | RuntimeException e) {
            close(false);
            throw e;
        }
    }

    private final class Visit implements SettingsVisit {

        private final String modem;

        private Visit(String modem) {
            this.modem = modem;
        }

        @Override
        public String modem() {
            return modem;
        }

        @Override
        public List<Difference> differences(SettingsBackup backup) {
            List<Difference> found = new ArrayList<>();
            settings.all().forEach((name, own) -> {
                String before = backup.values().get(name);
                if (before != null && !before.equals(now.get(name)) && !ModemSettings.ONLY_SHOWN.contains(name)) {
                    found.add(new Difference(name, Parameters.name(name), now.get(name), before));
                }
            });
            return found;
        }

        @Override
        public List<Difference> restore(List<Difference> chosen) throws IOException, InterruptedException {
            new Backups(configDir, ModemFolder.NAME).add(modem, settings.all());
            // Those the modem doesn't have now can't be compared, so only what was chosen counts.
            List<Difference> failed = new ArrayList<>();
            boolean locked = isLocked() && setAtPrompt(Setting.LOCK.command, "0");
            // Off meanwhile, or what it hears could get into the answers.
            String listen = now.get(Setting.LISTEN.command);
            if (listen != null && !listen.equals("0")) {
                settings.change(Setting.LISTEN.command, "0");
                settings.save();
                setAtPrompt(Setting.LISTEN.command, "0");
            }
            Difference lock = null;
            for (Difference difference : chosen) {
                if (difference.key().equals(Setting.LOCK.command)) {
                    lock = difference;
                } else if (difference.key().equals(Setting.LISTEN.command)) {
                    listen = difference.backup();
                } else if (!setAtPrompt(difference.key(), difference.backup())) {
                    failed.add(difference);
                }
            }
            if (listen != null && !listen.equals(now.get(Setting.LISTEN.command))
                    && !setAtPrompt(Setting.LISTEN.command, listen)) {
                chosen.stream().filter(one -> one.key().equals(Setting.LISTEN.command)).forEach(failed::add);
            }
            if (lock != null && !setAtPrompt(lock.key(), lock.backup())) {
                failed.add(lock);
            } else if (lock == null && locked) {
                setAtPrompt(Setting.LOCK.command, "1");
            }
            if (listen != null && listen.equals(now.get(Setting.LISTEN.command))) {
                // As it should be, so there is nothing to put back.
                settings.change(Setting.LISTEN.command, settings.own(Setting.LISTEN.command));
                settings.save();
            }
            settings.take(now);
            type.connectedTo(settings.all());
            return failed;
        }

        @Override
        public void close() {
            Ptc2exModemDriver.this.close(false);
        }
    }

    /**
     * To the modem's prompt.
     *
     * @throws IOException when it won't stop transmitting. It is left in Hostmode then, because at the prompt
     *                     what is typed could go to the other station.
     */
    private void leaveHostmode() throws IOException, InterruptedException {
        stopTransmitting();
        host.command(channel, "JHOST0");
        inHostmode = false;
        if (terminal.knock() != Terminal.Found.PROMPT) {
            throw new IOException("The PTC-IIex didn't come back to its prompt after Hostmode.\n"
                    + "Switch it off and on again, then connect.");
        }
    }

    private void stopTransmitting() throws IOException, InterruptedException {
        for (int i = 0; host.status().busy(); i++) {
            if (i == ABORT_TRIES) {
                throw new IOException("The PTC-IIex doesn't stop transmitting. Switch it off.");
            }
            host.command(channel, "#DD");
            for (long waited = 0; waited < ABORT_WAIT_MS && host.status().busy(); waited += ABORT_CHECK_MS) {
                Thread.sleep(ABORT_CHECK_MS);
            }
        }
    }

    // ---- the modem's news

    private void poll() {
        // Until it has said once that its status changed, it is asked every time. It may not know STATUS 2.
        boolean says = false;
        long asked = 0;
        try {
            while (!closed.get()) {
                boolean changed = false;
                for (int from : host.news()) {
                    if (from == HostLink.STATUS_CHANNEL) {
                        changed = true;
                    } else if (from >= 0 && from <= LAST_CHANNEL) {
                        fetch(from);
                    }
                }
                if (changed && !says) {
                    says = true;
                    debugLog.info("The modem says when its status changes, so it is only asked then and once a second");
                }
                if (changed || !says || System.nanoTime() - asked >= STATUS_MS * 1_000_000) {
                    host.status();
                    asked = System.nanoTime();
                }
                // Also when it is the same, because the tracker counts the time too. Another thread may have asked.
                LinkState state = tracker.status(host.known(), false);
                catchUpOnListen(state);
                seeChangeoverThrough(state);
                Thread.sleep(POLL_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            lost(e);
        }
    }

    /** News on another channel is about Packet. It is only taken so that it doesn't pile up in the modem. */
    private void fetch(int from) throws IOException, InterruptedException {
        for (int i = 0; i < MOST_NEWS && !closed.get(); i++) {
            Received news = host.next(from);
            if (news.code() == CrcPacket.OK) {
                return;
            }
            if (from != channel) {
                debugLog.info("Channel " + from + ", code " + news.code() + ", " + news.data().length + " bytes left out");
            } else if (news.code() == CrcPacket.LINK_NEWS) {
                tracker.linkNews(news.text());
            } else if (news.code() == CrcPacket.RECEIVED || news.code() == CrcPacket.HEARD) {
                tracker.text(news.text());
            } else {
                debugLog.info("Code " + news.code() + ": " + news.text());
            }
        }
    }

    @Override
    public LinkState linkState() throws IOException, InterruptedException {
        LinkTracker current = connected();
        return current.status(host.status(), true);
    }

    // ---- listening

    /**
     * The modem keeps this itself: it listens whenever nothing else is going on. Told so during a call or the Morse ID
     * after one, a real PTC-II says that it only listens, though it is still sending, and the next call lasts 4 s. So
     * then this waits until it is quiet.
     */
    @Override
    public void setListen(boolean on) throws IOException, InterruptedException {
        begin();
        try {
            LinkState found = linkState();
            if (on && found.mode() == Mode.OTHER) {
                throw new IOException("The PTC-IIex is not in Pactor standby.\nCurrent mode: " + found.modeName());
            }
            String value = on ? "1" : "0";
            if (mustWait(found)) {
                listenLater = value;
                debugLog.info("Listen " + (on ? "on" : "off") + " waits until the modem has stopped sending");
            } else {
                changeListen(value);
            }
        } finally {
            action.unlock();
        }
    }

    private boolean mustWait(LinkState state) {
        LinkTracker current = tracker;
        return current.isCalling() || state.mode() == Mode.ARQ && !current.linked();
    }

    /** Caller holds the action lock. */
    private void changeListen(String value) throws IOException, InterruptedException {
        if (!value.equals(settings.own(Setting.LISTEN.command))) {
            // Before the change, or a crash right after it would lose the modem's own.
            noteListen(value);
        }
        command("%L " + value);
        noteListen(value);
        listenLater = null;
    }

    /** The change of Listen that waited, once it can be made. Runs on the poll thread, so it never waits itself. */
    private void catchUpOnListen(LinkState state) throws InterruptedException {
        if (listenLater == null || mustWait(state) || !action.tryLock()) {
            return;
        }
        try {
            String value = listenLater;
            // An action may have begun a call since.
            if (value != null && !mustWait(state)) {
                changeListen(value);
            }
        } catch (IOException e) {
            // If the connection is lost, the next poll says so.
            debugLog.info("Listen not changed: " + reason(e));
            if (!aborting) {
                listenLater = null;
            }
        } finally {
            action.unlock();
        }
    }

    private void noteListen(String value) throws IOException {
        now.put(Setting.LISTEN.command, value);
        settings.change(Setting.LISTEN.command, value);
        settings.save();
    }

    /** Runs on the poll thread, so it never waits itself. */
    private void seeChangeoverThrough(LinkState state) throws IOException, InterruptedException {
        if (!action.tryLock()) {
            return;
        }
        try {
            changeover.look(state);
        } finally {
            action.unlock();
        }
    }

    // ---- a call

    @Override
    public void call(String callsign, boolean longPath) throws IOException, InterruptedException {
        String to = callsign.strip().toUpperCase(Locale.ROOT);
        if (!CALLSIGN.matcher(to).matches()) {
            throw new IOException("The PTC-IIex can only call callsigns of 2 to 8 characters.");
        }
        begin();
        try {
            // Before the command, so an answer can't come first.
            LinkTracker current = connected();
            if (current.isCalling()) {
                // That call goes on, and it must still be possible to cancel it.
                throw new StillSending("The PTC-IIex is still busy.");
            }
            awaitIdle();
            current.calling(to, longPath);
            try {
                command("C " + (longPath ? "!" : "") + to);
            } catch (IOException | InterruptedException e) {
                if (current.linked()) {
                    // It did call, and the other station was quick.
                    return;
                }
                current.abandoned();
                if (!stopNow()) {
                    current.callGoesOn();
                    if (e instanceof IOException failure) {
                        throw new StillSending(aborting ? reason(failure)
                                : "The PTC-IIex may still be calling. " + reason(failure));
                    }
                }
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
            LinkTracker current = connected();
            // First, because the modem's own news of its end is none for the program.
            current.abandoned();
            if (!stopNow()) {
                current.callGoesOn();
                throw new IOException(aborting ? "stopped by Abort." : "The PTC-IIex may still be calling.");
            }
        } finally {
            action.unlock();
        }
        return "DD";
    }

    // ---- a link

    @Override
    public String sendText(String text) throws IOException, InterruptedException {
        return sendWith(text, null) + " char(s)";
    }

    /** The modem disconnects once it has sent everything. */
    @Override
    public String sendThenDisconnect(String text) throws IOException, InterruptedException {
        sendWith(text, "D");
        return "D";
    }

    /** Unlike {@code %O}, this doesn't take the link when the other end is sending. */
    @Override
    public String sendThenChangeover(String text) throws IOException, InterruptedException {
        sendWith(text, "%Q");
        return "%Q";
    }

    /** @param then a command for after the text, or null @return how many characters */
    private int sendWith(String text, String then) throws IOException, InterruptedException {
        byte[] data = data(text);
        begin();
        try {
            connected();
            if (data.length > 0) {
                changeover.beforeText();
                send(data);
                changeover.textGiven(data.length);
            }
            if (then != null) {
                command(then);
                if (then.equals("%Q")) {
                    changeover.asked(false);
                } else {
                    changeover.forget();
                }
            }
        } finally {
            action.unlock();
        }
        return data.length;
    }

    /** Whether the modem may put text of its own into a link: its connect text, or answers to the other station. */
    private boolean sendsByItself() {
        return takesCommands() || !"0".equals(now.getOrDefault("CMSG", "0"));
    }

    /** Only the sending end can disconnect at once, so as IRS this takes the link first. */
    @Override
    public String disconnectNow(String farewell) throws IOException, InterruptedException {
        begin();
        try {
            boolean take = linkState().role() == Role.IRS;
            changeover.forget();
            if (take) {
                command("%I");
            }
            command("%C");
            send(data(farewell));
            command("D");
            return (take ? "%I, %C" : "%C") + (farewell.isEmpty() ? " then D" : ", then " + farewell + " + D");
        } finally {
            action.unlock();
        }
    }

    @Override
    public String changeoverNow() throws IOException, InterruptedException {
        begin();
        try {
            command("%C");
            command("%Q");
            changeover.asked(true);
        } finally {
            action.unlock();
        }
        return "%C then %Q";
    }

    @Override
    public String seize() throws IOException, InterruptedException {
        begin();
        try {
            command("%I");
        } finally {
            action.unlock();
        }
        return "%I";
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

    /** After every change of a setting that counts here. Guarded like {@link #now}. */
    private void learnOnAir() {
        int tones = number(ModemSettings.TONES, 0);
        int center = switch (tones) {
            case 1 -> 2200;
            case 2 -> (number("MARK", 1400) + number("SPACE", 1200)) / 2;
            case 4 -> 1500;
            case 5 -> 1700;
            default -> 1300;
        };
        int level = number(Setting.HIGHEST_LEVEL.command, 2);
        // With the other tones, no link goes higher than Pactor-II.
        onAir = new OnAirSignal(center, tones < 3 ? Math.min(level, 2) : level);
    }

    /** @param standard the factory's, when the modem didn't show it */
    private int number(String setting, int standard) {
        String has = now.get(setting);
        return has != null && has.matches("\\d{1,4}") ? Integer.parseInt(has) : standard;
    }

    /** The repeat count needs a command of its own: with both in one, the modem ignores it. */
    @Override
    public String sendFec(String text, Fec how) throws IOException, InterruptedException {
        if (!fec.allows(how)) {
            throw new IOException("This PTC-IIex can't send FEC as " + how.label() + ".");
        }
        int mode = Ptc2exModem.unproto(how);
        byte[] data = data(text);
        begin();
        try {
            LinkTracker current = connected();
            awaitIdle();
            current.sendingFec(how);
            try {
                command("#U *" + how.times());
                command("#U " + mode);
                awaitFec(current);
                send(data);
                command("#D");
            } catch (IOException | InterruptedException | RuntimeException e) {
                current.fecFailed();
                if (!stopNow()) {
                    current.fecGoesOn(how);
                    if (e instanceof IOException failure) {
                        throw new StillSending(aborting ? reason(failure)
                                : "The PTC-IIex may still be sending. Press Abort. " + reason(failure));
                    }
                }
                throw e;
            }
        } finally {
            action.unlock();
        }
        return "U " + mode + "*" + how.times() + " + " + data.length + " char(s) + D";
    }

    /** The end of a call or link is announced a moment before the modem stops sending. */
    private void awaitIdle() throws IOException, InterruptedException {
        for (long waited = 0; host.status().busy(); waited += ABORT_CHECK_MS) {
            stopIfAborting();
            if (waited >= FINISH_MS || connected().busy()) {
                throw new IOException("The PTC-IIex is still busy.");
            }
            Thread.sleep(ABORT_CHECK_MS);
        }
    }

    private void awaitFec(LinkTracker current) throws IOException, InterruptedException {
        for (long waited = 0; !current.awaitFec(FEC_CHECK_MS); waited += FEC_CHECK_MS) {
            stopIfAborting();
            if (waited >= FEC_START_MS) {
                throw new IOException("The PTC-IIex didn't start sending FEC.");
            }
        }
    }

    /**
     * Takes the modem off the air after something that went wrong, and for a cancel. An abort or the end of the
     * connection that is waiting goes first, and does it then. An interrupt is set aside until this is over. Caller
     * holds the action lock.
     *
     * @return false when it may still be transmitting
     */
    private boolean stopNow() {
        boolean interrupted = Thread.interrupted();
        try {
            for (int tries = 1; tries <= STOP_TRIES && isOpen() && !aborting; tries++) {
                try {
                    host.command(channel, "#DD");
                    for (long waited = 0; waited < ABORT_WAIT_MS && !aborting; waited += ABORT_CHECK_MS) {
                        if (!host.status().busy()) {
                            return true;
                        }
                        Thread.sleep(ABORT_CHECK_MS);
                    }
                    debugLog.info("Stop: still on the air (try " + tries + ")");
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

    // ---- getting out

    /** {@code #DD} works for a link, a call and FEC alike. Plain {@code D} is refused during FEC. */
    @Override
    public boolean abort(AbortWhat what, AbortProgress progress) throws InterruptedException {
        Mode unwanted = what == AbortWhat.FEC ? Mode.FEC : Mode.ARQ;
        aborting = true;
        action.lockInterruptibly();
        try {
            aborting = closed.get();
            LinkTracker current = tracker;
            // A link the modem has already ended needs no commands.
            if (what == AbortWhat.LINK && current != null && !current.linked() && isDown(unwanted)) {
                current.abandoned();
                return true;
            }
            for (int tries = 1; tries <= ABORT_TRIES; tries++) {
                try {
                    command("#DD");
                    progress.attempted();
                    for (long waited = 0; waited < ABORT_WAIT_MS; waited += ABORT_CHECK_MS) {
                        if (isDown(unwanted)) {
                            connected().abandoned();
                            return true;
                        }
                        Thread.sleep(ABORT_CHECK_MS);
                    }
                    debugLog.info("Abort: still up (try " + tries + ")");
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

    private boolean isDown(Mode unwanted) throws InterruptedException {
        try {
            return linkState().mode() != unwanted;
        } catch (IOException e) {
            debugLog.info("Abort: mode not read: " + reason(e));
            return false;
        }
    }

    // ---- what the PTC-IIex doesn't have

    @Override
    public boolean transmitInhibited() {
        return false;
    }

    @Override
    public void setTransmitInhibit(boolean on) throws IOException {
        throw new IOException("The PTC-IIex can't block transmitting.");
    }

    /** It has one, but {@link Setting#DIRECT_BOX} and {@link Setting#REMOTE} keep other stations out of it. */
    @Override
    public Boolean mailboxOn() {
        return false;
    }

    @Override
    public void turnMailboxOff() {
        // It is off for other stations as long as this is connected.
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
            throw new IOException(closed.get() ? "The PTC-IIex is not connected." : "stopped by Abort.");
        }
    }

    private LinkTracker connected() throws IOException {
        LinkTracker current = tracker;
        if (current == null || !isOpen()) {
            throw new IOException("The PTC-IIex is not connected.");
        }
        return current;
    }

    /** On the Pactor channel. @return what the modem answered, if anything */
    private String command(String command) throws IOException, InterruptedException {
        stopIfAborting();
        Received reply = host.command(channel, command);
        // It also refuses with the code for an ordinary answer.
        if (reply.code() == CrcPacket.REFUSED || reply.text().contains("NOT CONNECTED")) {
            throw new IOException(command + " was refused: " + reply.text());
        }
        return reply.text();
    }

    private void send(byte[] data) throws IOException, InterruptedException {
        for (int from = 0; from < data.length; from += CrcPacket.MAX_DATA) {
            stopIfAborting();
            Received reply = host.text(channel, Arrays.copyOfRange(data, from,
                    Math.min(data.length, from + CrcPacket.MAX_DATA)));
            if (reply.code() == CrcPacket.REFUSED) {
                throw new IOException("The PTC-IIex didn't take the text: " + reply.text());
            }
        }
    }

    /**
     * ASCII with CR line ends, the last line included. Nothing for no text. In Hostmode no character is a
     * command.
     */
    static byte[] data(String text) {
        String lines = text.replace("\r\n", "\r").replace('\n', '\r');
        return (lines.isEmpty() || lines.endsWith("\r") ? lines : lines + "\r").getBytes(StandardCharsets.US_ASCII);
    }

    // ---- commands the user writes

    @Override
    public void macroCommand(String command) throws IOException, InterruptedException {
        String refusal = Commands.refusal(command);
        if (refusal != null) {
            throw new IOException(refusal);
        }
        begin();
        try {
            connected();
            unseenChanges |= Commands.mayChangeASetting(command);
            changeover.forget();
            command(command.strip());
        } finally {
            action.unlock();
        }
    }

    /** The answer shows in the Debug Monitor by itself. */
    @Override
    public void sendTyped(List<String> typed) throws IOException, InterruptedException {
        String command = typed.getFirst().strip();
        String refusal = Commands.refusal(command);
        if (refusal != null) {
            throw new IOException(refusal);
        }
        connected();
        unseenChanges |= Commands.mayChangeASetting(command);
        host.command(channel, command);
    }
}
