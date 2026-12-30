package com.pactorratt.alpha.modem.dragon;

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
import com.pactorratt.alpha.modem.dragon.CrcPacket.Received;
import com.pactorratt.alpha.modem.dragon.OwnSettings.Change;
import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * One connection to a P4dragon. What it can do is in {@link DragonModem}.
 *
 * <p><b>Hostmode.</b> All settings are read, set and checked at the modem's prompt first, because Hostmode can't show
 * them. From then on the modem stays in Hostmode until {@link #close}, and is given its own settings back at the prompt
 * again. A PTC-II also takes a main menu command in Hostmode, with a {@code #} in front, but the manual doesn't have
 * that, and the modem never says whether it worked. So it is only used where there is no other way: to send FEC, and to
 * stop at once.
 *
 * <p><b>Compatibility.</b> The modem works in its PTC-II compatibility mode, as it does when it is new. In that mode it
 * takes a 3 as the highest Pactor level for a 4 (manual, PTCComp). See {@link #levelInNativeMode}.
 *
 * <p><b>Settings.</b> At each connect the modem's own are backed up ({@link Backups}). What is changed on the modem
 * is put back in {@link #close}, or at the next connect if the program didn't get that far ({@link OwnSettings}).
 * The one exception is the FEC repeat count, which the modem never shows.
 *
 * <p><b>License.</b> Nothing depends on it. The PTC-IIpro's manual lists Pactor-III among what needs one. The
 * P4dragon's has the same text about LICENSE, without that list.
 */
final class DragonModemDriver implements ModemDriver {

    /** The highest that isn't one of the modem's special ones. */
    private static final int LAST_CHANNEL = 31;
    /** What most programs set, and what the modem starts with. */
    private static final int[] USUAL_CHANNELS = {31, 4};

    /** For PTCCOMP: the P4dragon's native mode, and the first of its two PTC-II compatibility modes. */
    private static final String NATIVE = "0";
    private static final String COMPATIBLE = "1";
    /** For MYLEVEL. In a compatibility mode, the first is taken for the second. */
    private static final String LEVEL_3 = "3";
    private static final String LEVEL_4 = "4";

    private static final long POLL_MS = 100;
    /** How often it is asked for its status when it hasn't said that it changed. It doesn't say so for the Pactor level. */
    private static final long STATUS_MS = 1_000;
    /** What one channel may have to say before the others get their turn. */
    private static final int MOST_NEWS = 20;

    /** From the start command to the status showing FEC. It took 0.2 s. */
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

    private static final int LEAVE_TRIES = 3;

    /** What the modem takes as a callsign: 2 to 8 characters. It cuts off longer ones, which is another station. */
    private static final Pattern CALLSIGN = Pattern.compile("[A-Z0-9/-]{2,8}");

    private final DebugLog debugLog;
    private final Path configDir;
    private final DragonModem type;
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
    /** What the modem has now, by command. Null when that couldn't be made out. Guarded like {@link #settings}. */
    private final Map<String, String> now = new LinkedHashMap<>();
    /**
     * A command that the driver knows nothing of may have changed a setting: one of the user's, or of the station it is
     * linked with. So all have to be looked at afterwards.
     */
    private volatile boolean unseenChanges;

    DragonModemDriver(DriverContext context, DragonModem type) {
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
            debugLog.info("P4dragon connect failed: " + reason(e));
            close(false);
            return OpenResult.failed(reason(e));
        }
    }

    private OpenResult connect(String callsign, OptionValues options, ModemPrompts prompts)
            throws IOException, InterruptedException {
        if (!callsign.isEmpty() && !CALLSIGN.matcher(callsign).matches()) {
            return OpenResult.failed("The P4dragon takes callsigns of 2 to 8 characters: letters, digits, / and -.\n"
                    + "Change yours (" + callsign + ") under Settings → Program.");
        }
        ModemSettings shown = reach(options, prompts);
        if (shown == null) {
            close(false);
            return OpenResult.cancelled();
        }
        new Backups(configDir, shown.folder()).add(shown.about(settings.own(Setting.CALLSIGN.command)), settings.all());
        type.connectedTo(settings.all());
        setUp(wanted(callsign, options), prompts);
        type.calls(now.get(ModemSettings.TIMEOUT));
        noteForTheLog(shown);
        // A message to the user can have been open for a while. If someone called meanwhile, this would go to them.
        if (terminal.knock() != Terminal.Found.PROMPT) {
            throw new IOException("Someone may have called the P4dragon while it was being set up.\n"
                    + "Wait until that is over, then connect again.");
        }
        // It takes no calls and can't make any while its PACTOR monitor runs. That isn't a setting it shows.
        tryAtPrompt("PMONITOR STOP");

        terminal.enterHostmode();
        inHostmode = true;
        inHostmode = host.answers();
        if (!inHostmode) {
            throw new IOException("The P4dragon didn't go into Hostmode.");
        }
        channel = pactorChannel(shown.hostChannel());
        String mycall = callsignInHostmode(callsign);

        learnOnAir();
        tracker = new LinkTracker(listener, debugLog);
        changeover = new Changeover(host, channel, tracker, this::sendsByItself, debugLog);
        Thread thread = new Thread(this::poll, "dragon-poll");
        thread.setDaemon(true);
        poller = thread;
        thread.start();
        return OpenResult.connected(shown.name(), mycall);
    }

    /** What someone who reads the log later would ask. */
    private void noteForTheLog(ModemSettings shown) {
        if (!shown.licensed()) {
            debugLog.info("The modem doesn't say that it has a permanent license. Its manual doesn't tie Pactor-III or "
                    + "Pactor-4 to one, so nothing is held back");
        }
        String tones = now.get(ModemSettings.TONES);
        if (tones != null && tones.compareTo("3") < 0) {
            debugLog.info("Links stay at Pactor-II or below, because TONES is " + tones + " and not 3 or more");
        }
    }

    /**
     * Gets to the modem's prompt and reads its settings. Changes nothing on it for longer than a moment.
     *
     * @return null when the user said no to a question
     */
    private ModemSettings reach(OptionValues options, ModemPrompts prompts) throws IOException, InterruptedException {
        ByteLink opened = context.comPorts().get();
        port = opened;
        if (context.traffic() != null) {
            opened.addByteListener(context.traffic());
        }
        PortSettings where = DragonModem.PORT.settings(options);
        try {
            opened.open(where);
        } catch (IOException e) {
            throw new IOException(reason(e) + ".\nIs the P4dragon connected by USB and switched on, and is SCS's USB "
                    + "driver installed?\nNo other program may be using the port.", e);
        }
        terminal = new Terminal(opened, debugLog);
        host = new HostLink(opened, debugLog);
        reachPrompt(where);
        stopListening();
        unlock();

        ModemSettings shown = ModemSettings.read(terminal, debugLog);
        String model = shown.model();
        if (!shown.isDragon() && model != null && ModemSettings.OTHER_DRIVERS.containsKey(model)) {
            throw new IOException("This is a " + model + ". Pick " + ModemSettings.OTHER_DRIVERS.get(model)
                    + " under Settings → Modem, then connect.");
        }
        if (!shown.isDragon() && !confirmModel(prompts, model)) {
            return null;
        }
        now.putAll(shown.values());
        settings.take(shown.values());
        checkOwnLevel();
        return shown;
    }

    /**
     * At the prompt. With {@code LISTEN} on, as in a new modem, what it hears of others gets into its answers there, and a
     * number in that can look like a setting's value (seen on 2026-12-30). So it is off until all are back.
     */
    private void stopListening() throws IOException, InterruptedException {
        String listen = Setting.LISTEN.command;
        String has = ModemSettings.now(terminal, listen);
        if (has != null && !has.equals("0")) {
            debugLog.info("Listen is off until the modem has its own settings again");
            settings.early(listen, has, "0");
            set(listen, "0");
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
        set(lock, "0");
    }

    /** Whatever mode it is in, except in the middle of something in terminal mode, which isn't ours to end. */
    private void reachPrompt(PortSettings where) throws IOException, InterruptedException {
        Terminal.Found found = terminal.knock();
        if (found == Terminal.Found.SILENT && host.answers()) {
            debugLog.info("The modem is in Hostmode already. Leaving it to read the settings.");
            inHostmode = true;
            channel = pactorChannel(-1);
            leaveHostmode();
            return;
        }
        if (found == Terminal.Found.BUSY) {
            throw new IOException("The P4dragon is in a call, a link or a transmission that PactorRATT didn't start.\n"
                    + "Wait until it ends, or switch the modem off and on again, then connect.");
        }
        if (found != Terminal.Found.PROMPT) {
            throw new IOException(found == Terminal.Found.SILENT
                    ? "No answer from a P4dragon on " + where.port() + " at " + where.summary() + ".\n"
                    + "Is it switched on, and is this its port? On USB it only answers at " + DragonModem.USB_BAUD
                    + " baud.\n"
                    + "If all that is right, switch it off and on again, wait until it has started, then connect."
                    : "Something answered on " + where.port() + ", but not with the P4dragon's prompt (cmd:).\n"
                    + "Check the modem and the port under Settings → Modem. If they are right, the P4dragon may be\n"
                    + "in another mode or menu: switch it off and on again, then connect.");
        }
    }

    private static boolean confirmModel(ModemPrompts prompts, String model) throws InterruptedException {
        return prompts.confirm("Another modem", model == null
                        ? "This modem doesn't say which SCS modem it is." : "This is an SCS " + model + ".", "",
                "This driver is for the DR-7000, DR-7400 and DR-7800. Others may work much the same.\n"
                        + "Continue connecting at your own risk?");
    }

    /**
     * The modem's own setting says which one it is, and Pactor works on no other (manual, PTChn). On a PTC-II, only
     * that one answers {@code %T}. That finds it while the setting isn't known, and otherwise only goes into the log.
     *
     * @param stored what the modem said at its prompt, or -1
     */
    private int pactorChannel(int stored) throws IOException, InterruptedException {
        int[] order = stored > 0 ? new int[] {stored}
                : IntStream.concat(IntStream.of(USUAL_CHANNELS), IntStream.rangeClosed(1, LAST_CHANNEL))
                        .distinct().toArray();
        for (int tried : order) {
            if (host.command(tried, "%T").code() == CrcPacket.ANSWER) {
                debugLog.info("Pactor is on channel " + tried);
                return tried;
            }
        }
        debugLog.info("Channel " + order[0] + " is taken for Pactor's, though it doesn't answer %T as on a PTC-II");
        return order[0];
    }

    /**
     * No other callsign may go on the air. It was set at the prompt, and on a PTC-II this is the same one, so this only
     * makes sure.
     *
     * @param wanted may be empty
     * @return what the modem uses
     */
    private String callsignInHostmode(String wanted) throws IOException, InterruptedException {
        Received has = host.command(channel, "I");
        if (!wanted.isEmpty() && !has.text().strip().equals(wanted)) {
            debugLog.info("In Hostmode the callsign is " + has.text().strip() + ", so it is set there too");
            settings.change(Setting.CALLSIGN.command, wanted);
            settings.save();
            host.command(channel, "I " + wanted);
            has = host.command(channel, "I");
        }
        return has.code() == CrcPacket.ANSWER ? has.text().strip() : now.get(Setting.CALLSIGN.command);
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
            debugLog.info("The P4dragon's settings weren't all put back; the next connect will: " + reason(e));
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
                asked.warn("The modem may still be transmitting", "The P4dragon didn't confirm that it has stopped.\n"
                        + "Look at the radio. If it is still transmitting, switch the modem off.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "dragon-warning");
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
            debugLog.info("P4dragon lost: " + reason(e) + (restarted ? " It has restarted." : ""));
            listener.connectionLost(restarted ? "the P4dragon has restarted.\nConnect again." : reason(e));
        }
    }

    /**
     * One that doesn't answer in Hostmode any more can be at its prompt again, when it was without power for a moment.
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

    /** What this driver needs, and the user's own from the program's settings. */
    private Map<Setting, String> wanted(String callsign, OptionValues options) {
        Map<Setting, String> wanted = new EnumMap<>(Setting.class);
        wanted.put(Setting.LOCK, "0");
        String mode = settings.own(ModemSettings.COMPATIBILITY);
        wanted.put(Setting.COMPATIBILITY, mode == null || mode.equals(NATIVE) ? COMPATIBLE : mode);
        int level = DragonModem.LEVELS.indexOf(options.get(DragonModem.HIGHEST_LEVEL)) + 1;
        wanted.put(Setting.HIGHEST_LEVEL, String.valueOf(level));
        if (!callsign.isEmpty()) {
            wanted.put(Setting.CALLSIGN, callsign);
        }
        if (options.get(DragonModem.PSK_LEVEL) != null) {
            wanted.put(Setting.PSK_LEVEL, String.valueOf(options.get(DragonModem.PSK_LEVEL)));
        }
        if (options.get(DragonModem.FSK_LEVEL) != null) {
            wanted.put(Setting.FSK_LEVEL, String.valueOf(options.get(DragonModem.FSK_LEVEL)));
        }
        wanted.put(Setting.DIRECT_BOX, "0");
        wanted.put(Setting.REMOTE, "0");
        wanted.put(Setting.CONNECT_TEXT, "0");
        wanted.put(Setting.CHANGEOVER_ON_EMPTY_LINE, "0");
        wanted.put(Setting.AUTO_CHANGEOVER, "0");
        wanted.put(Setting.LISTEN, "0");
        wanted.put(Setting.STATUS_NEWS, "2");
        return wanted;
    }

    /**
     * At the prompt: what is wanted instead of the modem's own. After a crash, the modem can also still have something
     * that isn't wanted any more. What the modem doesn't show is left alone, because it couldn't be put back.
     *
     * @param ours the ones from {@link #wanted}. The rest are the user's, in {@link InitFile}.
     */
    private void setUp(Map<Setting, String> ours, ModemPrompts prompts) throws IOException, InterruptedException {
        List<String> problems = new ArrayList<>();
        Map<String, String> init = type.initFile(configDir).read(problems);
        Map<String, String> wanted = settings.all();
        wanted.keySet().removeAll(ModemSettings.ONLY_SHOWN);
        wanted.replaceAll(Parameters::usual);
        init.forEach((name, value) -> {
            if (wanted.replace(name, value) == null) {
                problems.add(name + " = " + value + ": this P4dragon doesn't show that it has this one.");
            }
        });
        ours.forEach((setting, value) -> wanted.replace(setting.command, init.getOrDefault(setting.command, value)));
        // First, so that the next connect can put them back if the program ends in the middle.
        wanted.forEach((name, value) -> {
            if (!value.equals(settings.own(name))) {
                settings.change(name, value);
            }
        });
        settings.save();
        if (isLocked()) {
            set(Setting.LOCK.command, "0");
        }
        for (Map.Entry<String, String> want : wanted.entrySet()) {
            String name = want.getKey();
            if (!want.getValue().equals(now.get(name)) && !set(name, want.getValue())) {
                String has = now.get(name);
                String problem = name + " = " + want.getValue() + ": the P4dragon "
                        + (has == null ? "doesn't show whether it took it." : "didn't take it, and has " + has + ".");
                if (!init.containsKey(name) && (isDriversOwn(name) || Parameters.usual(name, null) != null)) {
                    debugLog.info(problem);
                } else {
                    problems.add(problem);
                }
                if (has == null) {
                    continue;
                }
            }
            settings.change(name, now.get(name));
        }
        settings.save();
        if (!problems.isEmpty()) {
            prompts.warn("Modem settings not used", "The P4dragon keeps its own settings for these. They are in "
                    + ModemFolder.in(configDir).resolve(InitFile.FILE_NAME) + " or under Settings → Modem:\n\n"
                    + String.join("\n", problems));
        }
        warnAboutLevel(ours.get(Setting.HIGHEST_LEVEL), prompts);
    }

    /** Then the user didn't ask for it, so a problem with it only goes into the log. */
    private static boolean isDriversOwn(String name) {
        return !name.equals(Setting.PSK_LEVEL.command) && !name.equals(Setting.FSK_LEVEL.command)
                && Stream.of(Setting.values()).anyMatch(setting -> setting.command.equals(name));
    }

    private void warnAboutLevel(String wanted, ModemPrompts prompts) throws InterruptedException {
        String has = now.get(ModemSettings.LEVEL);
        if (has == null || has.equals(wanted)) {
            return;
        }
        int level = Integer.parseInt(has);
        prompts.warn("Highest Pactor level", "You chose " + Fec.levelName(Integer.parseInt(wanted))
                + " as the highest Pactor level, but the P4dragon stays at " + Fec.levelName(level) + ".\n"
                + (level > Integer.parseInt(wanted) ? "A link can go up to that if the other station can."
                : "A link won't go higher than that."));
    }

    /** Then it takes no changes. */
    private boolean isLocked() {
        return "1".equals(now.get(Setting.LOCK.command));
    }

    /** In one of the PTC-II compatibility modes. */
    private boolean isCompatible() {
        String mode = now.get(ModemSettings.COMPATIBILITY);
        return mode != null && !mode.equals(NATIVE);
    }

    /** At the prompt. @return true when the modem has it now */
    private boolean set(String name, String value) throws IOException, InterruptedException {
        boolean level = name.equals(ModemSettings.LEVEL);
        if (!level || !value.equals(LEVEL_3) || !isCompatible()) {
            setAndRead(name, value);
        }
        if (level && isCompatible() && !value.equals(now.get(name))) {
            levelInNativeMode(value);
        }
        if (name.equals(ModemSettings.COMPATIBILITY) && now.containsKey(ModemSettings.LEVEL)) {
            // It may have changed along.
            look(ModemSettings.LEVEL);
        }
        return value.equals(now.get(name));
    }

    private void setAndRead(String name, String value) throws IOException, InterruptedException {
        terminal.ask(name + " " + value);
        now.put(name, ModemSettings.now(terminal, name));
    }

    /** Asks the modem what it has now. */
    private void look(String name) throws IOException, InterruptedException {
        now.put(name, ModemSettings.now(terminal, name));
        if (name.equals(ModemSettings.LEVEL) && LEVEL_3.equals(now.get(name)) && isCompatible()) {
            levelInNativeMode(null);
        }
    }

    /** The first look at it, when nothing has been changed yet. */
    private void checkOwnLevel() throws IOException, InterruptedException {
        if (!LEVEL_3.equals(now.get(ModemSettings.LEVEL)) || !isCompatible()) {
            return;
        }
        // Not when it is one of ours from before a crash.
        boolean own = !settings.changes().containsKey(ModemSettings.LEVEL);
        levelInNativeMode(null);
        String real = now.get(ModemSettings.LEVEL);
        if (own && real != null) {
            settings.correct(ModemSettings.LEVEL, real);
        }
    }

    /**
     * Looks at the highest Pactor level, or sets it, with the PTC-II compatibility mode off for a moment. In that mode
     * the modem makes a 4 of the 3 in {@code MYLEVEL 3} (manual, PTCComp), so a 3 can only be set this way. The manual
     * doesn't say what it shows in that mode, so a 3 that is seen there is only sure once it was seen here too.
     *
     * @param level to set, or null
     */
    private void levelInNativeMode(String level) throws IOException, InterruptedException {
        String mode = now.get(ModemSettings.COMPATIBILITY);
        if (!NATIVE.equals(settings.own(ModemSettings.COMPATIBILITY))) {
            // First, so that it can be put back if the program ends in the middle. If this is the modem's own mode,
            // what is noted about the other one has to stay until the modem is back in it.
            settings.change(ModemSettings.COMPATIBILITY, NATIVE);
            settings.save();
        }
        setAndRead(ModemSettings.COMPATIBILITY, NATIVE);
        if (level != null) {
            terminal.ask(ModemSettings.LEVEL + " " + level);
        }
        String real = ModemSettings.now(terminal, ModemSettings.LEVEL);
        setAndRead(ModemSettings.COMPATIBILITY, mode);
        if (mode.equals(now.get(ModemSettings.COMPATIBILITY))) {
            settings.change(ModemSettings.COMPATIBILITY, mode);
            settings.save();
        }
        String shown = ModemSettings.now(terminal, ModemSettings.LEVEL);
        debugLog.info("Highest Pactor level: " + real + " in native mode, then shown as " + shown + " in mode " + mode);
        // Going back to that mode could have changed it as well.
        now.put(ModemSettings.LEVEL, LEVEL_3.equals(real) && LEVEL_4.equals(shown) ? shown : real);
    }

    /** At the prompt: a command that isn't worth failing for. An older firmware may not have it. */
    private void tryAtPrompt(String command) throws IOException, InterruptedException {
        debugLog.info(command + ": " + terminal.ask(command).replace("\n", " | "));
    }

    /** Caller holds the action lock. */
    private void putBack() throws IOException, InterruptedException {
        Map<String, Change> changes = settings.changes();
        if (!inHostmode) {
            // Cancelled while they were being set. What is typed next must not be added to half a command.
            if (terminal.knock() != Terminal.Found.PROMPT) {
                throw new IOException("The P4dragon isn't at its prompt.");
            }
            if (isLocked()) {
                unlock();
            }
            Map<String, String> own = settings.all();
            own.keySet().retainAll(settings.changes().keySet());
            for (String name : own.keySet()) {
                look(name);
            }
            loadBack(own);
            return;
        }
        if (channel == 0) {
            // Cancelled right after it went into Hostmode.
            channel = pactorChannel(-1);
        }
        leaveHostmode();
        if (settings.all().isEmpty()) {
            // Not read yet, so nothing was changed either. What a crash left behind is still for the next connect.
            return;
        }
        if (unseenChanges || isLocked()) {
            // They may have locked it.
            unlock();
        }
        Map<String, String> own = settings.all();
        Map<String, String> before = new HashMap<>(now);
        if (unseenChanges) {
            // What has changed isn't known, so this looks at everything.
            now.clear();
            now.putAll(ModemSettings.read(terminal, debugLog).values());
            if (now.containsKey(ModemSettings.LEVEL)) {
                look(ModemSettings.LEVEL);
            }
        } else {
            own.keySet().removeIf(name -> !changes.containsKey(name)
                    && Stream.of(Setting.values()).noneMatch(setting -> setting.command.equals(name)));
            for (String name : own.keySet()) {
                look(name);
            }
        }
        // Before they go back: Hostmode says OK to everything, so only this shows whether a change there worked.
        for (String name : own.keySet()) {
            boolean same = Objects.equals(before.get(name), now.get(name));
            if (!same || changes.containsKey(name)) {
                debugLog.info("After Hostmode, " + name + " is " + told(name, now.get(name))
                        + (same ? ", as it was set" : ", and was " + told(name, before.get(name)) + " before"));
            }
        }
        loadBack(own);
    }

    /**
     * The order to put settings back in. The lock blocks changes to the others, so it is last. Before it comes Listen,
     * because what the modem hears could get into its answers, and before that the compatibility mode, so that the others
     * are set and checked in the mode they were used in.
     */
    private static int turn(String name) {
        return name.equals(Setting.LOCK.command) ? 3 : name.equals(Setting.LISTEN.command) ? 2
                : name.equals(ModemSettings.COMPATIBILITY) ? 1 : 0;
    }

    /**
     * At the prompt: gives the modem back what isn't as it was. The file goes once all is back, and otherwise stays
     * for the next connect.
     */
    private void loadBack(Map<String, String> own) throws IOException, InterruptedException {
        List<String> order = new ArrayList<>(own.keySet());
        order.removeAll(ModemSettings.ONLY_SHOWN);
        order.sort(Comparator.comparingInt(DragonModemDriver::turn));
        boolean locked = isLocked();
        if (locked && order.stream().anyMatch(name -> !own.get(name).equals(now.get(name)))) {
            set(Setting.LOCK.command, "0");
        }
        for (String name : order) {
            if (!own.get(name).equals(now.get(name))) {
                set(name, own.get(name));
            }
        }
        if (locked && !isLocked() && !own.containsKey(Setting.LOCK.command)) {
            set(Setting.LOCK.command, "1");
        }
        // Only now, because the compatibility mode could have changed the level along.
        for (String name : order) {
            String back = own.get(name);
            String has = now.get(name);
            if (back.equals(has) || isNoCallsign(name, back)) {
                settings.change(name, back);
                continue;
            }
            debugLog.info(name + " is " + told(name, has) + " and should be " + told(name, back));
            if (has != null) {
                settings.change(name, has);
            }
        }
        settings.save();
    }

    /**
     * A new modem has {@code *SCSPTC*} for a callsign. It may not take that back, and then keeps the user's until it is
     * switched off. Nothing of its own is lost by that, so it is no reason to try again at each connect.
     */
    private boolean isNoCallsign(String name, String own) {
        if (!name.equals(Setting.CALLSIGN.command) || CALLSIGN.matcher(own).matches()) {
            return false;
        }
        debugLog.info("The modem had no callsign of its own, but " + own + ". It keeps " + now.get(name));
        return true;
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
            if (!shown.isDragon()) {
                throw new IOException("A backup is only for the same kind of modem. This is "
                        + (shown.model() == null ? "another one" : "a " + shown.model()) + ", not a P4dragon.");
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
            List<Difference> order = new ArrayList<>(chosen);
            // Off meanwhile, or what it hears could get into the answers.
            String listen = Setting.LISTEN.command;
            boolean listening = now.get(listen) != null && !now.get(listen).equals("0");
            if (listening && order.stream().noneMatch(difference -> difference.key().equals(listen))) {
                order.add(new Difference(listen, Parameters.name(listen), "0", now.get(listen)));
            }
            order.sort(Comparator.comparingInt(difference -> turn(difference.key())));
            boolean locked = isLocked() && set(Setting.LOCK.command, "0");
            if (listening) {
                settings.change(listen, "0");
                settings.save();
                set(listen, "0");
            }
            for (Difference difference : order) {
                set(difference.key(), difference.backup());
            }
            if (locked && order.stream().noneMatch(difference -> difference.key().equals(Setting.LOCK.command))) {
                set(Setting.LOCK.command, "1");
            }
            // Only now, because the compatibility mode could have changed the level along.
            List<Difference> failed = chosen.stream().filter(d -> !d.backup().equals(now.get(d.key()))).toList();
            if (failed.size() < chosen.size()) {
                // Or the modem would forget them when it is switched off. It then keeps all it has now, not only these.
                tryAtPrompt("SAP");
            }
            if (listening && !"0".equals(now.get(listen)) || chosen.stream().anyMatch(d -> d.key().equals(listen))) {
                // As it should be, so there is nothing to put back.
                settings.change(listen, settings.own(listen));
                settings.save();
            }
            settings.take(now);
            type.connectedTo(settings.all());
            return failed;
        }

        @Override
        public void close() {
            DragonModemDriver.this.close(false);
        }
    }

    // ---- out of Hostmode, and off the air

    /** In Hostmode, on the way out: at the prompt, what it hears would get into the answers. */
    private void endListening() throws IOException, InterruptedException {
        String listen = Setting.LISTEN.command;
        if (settings.own(listen) == null || !unseenChanges && "0".equals(now.get(listen))) {
            return;
        }
        settings.change(listen, "0");
        settings.save();
        host.command(channel, "%L 0");
        now.put(listen, "0");
    }

    /**
     * To the modem's prompt.
     *
     * @throws IOException also when it won't stop transmitting. It is left in Hostmode then, because at the prompt
     *                     what is typed could go to the other station.
     */
    private void leaveHostmode() throws IOException, InterruptedException {
        if (host.status().busy()) {
            endOnTheAir();
        }
        endListening();
        for (int tries = 1; tries <= LEAVE_TRIES; tries++) {
            host.leave(channel);
            Terminal.Found found = terminal.knock();
            // It may not have got it.
            inHostmode = found == Terminal.Found.SILENT && host.answers();
            if (found == Terminal.Found.PROMPT) {
                return;
            }
            if (!inHostmode) {
                break;
            }
        }
        throw new IOException("The P4dragon didn't come back to its prompt after Hostmode.");
    }

    /**
     * Stops a call, a link or FEC at once, without telling the other station. {@code #DD} does that on a PTC-II, and
     * other programs send it to a P4dragon. What its manual has is {@code D} twice (Hostmode, D), so every second try
     * is that.
     */
    private void stop(int tries) throws IOException, InterruptedException {
        if (tries % 2 == 1) {
            host.command(channel, "#DD");
        } else {
            host.command(channel, "D");
            host.command(channel, "D");
        }
    }

    /** Tries until it has stopped. */
    private void endOnTheAir() throws IOException, InterruptedException {
        for (int tries = 1; tries <= ABORT_TRIES; tries++) {
            if (aborting && !closed.get()) {
                throw new IOException("stopped by Abort.");
            }
            stop(tries);
            if (goesQuiet()) {
                return;
            }
        }
        throw new IOException("The P4dragon doesn't stop transmitting. Switch it off.");
    }

    private boolean goesQuiet() throws IOException, InterruptedException {
        for (long waited = 0; waited < ABORT_WAIT_MS; waited += ABORT_CHECK_MS) {
            if (!host.status().busy()) {
                return true;
            }
            Thread.sleep(ABORT_CHECK_MS);
        }
        return false;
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
                debugLog.info("Channel " + from + ", code " + news.code() + ", " + news.data().length
                        + " bytes left out");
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
                throw new IOException("The P4dragon is not in Pactor standby.\nCurrent mode: " + found.modeName());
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
        command("%L " + value);
        now.put(Setting.LISTEN.command, value);
        settings.change(Setting.LISTEN.command, value);
        settings.save();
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
            throw new IOException("The P4dragon can only call callsigns of 2 to 8 characters.");
        }
        begin();
        try {
            // Before the command, so an answer can't come first.
            LinkTracker current = connected();
            if (current.isCalling()) {
                // That call goes on, and it must still be possible to cancel it.
                throw new StillSending("The P4dragon is still busy.");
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
                                : "The P4dragon may still be calling. " + reason(failure));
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
                throw new IOException(aborting ? "stopped by Abort." : "The P4dragon may still be calling.");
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
        return Stream.of("CMSG", "REMOTE").anyMatch(one -> !"0".equals(now.getOrDefault(one, "0")));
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
        return DragonModem.FEC;
    }

    @Override
    public OnAirSignal onAir() {
        return onAir;
    }

    /** After every change of a setting that counts here. Guarded like {@link #now}. */
    private void learnOnAir() {
        int tones = number(ModemSettings.TONES, 4);
        int center = switch (tones) {
            case 1 -> 2200;
            case 2 -> (number("MARK", 1400) + number("SPACE", 1200)) / 2;
            case 4 -> 1500;
            case 5 -> 1700;
            default -> 1300;
        };
        int level = number(ModemSettings.LEVEL, 2);
        // With the other tones, no link goes higher than Pactor-II.
        onAir = new OnAirSignal(center, tones < 3 ? Math.min(level, 2) : level);
    }

    /** @param standard the factory's, when the modem didn't show it */
    private int number(String setting, int standard) {
        String has = now.get(setting);
        return has != null && has.matches("\\d{1,4}") ? Integer.parseInt(has) : standard;
    }

    /**
     * Hostmode has no command of its own for it in the manual, so this is how it goes on a PTC-II. The repeat count
     * needs a command to itself: with both in one, that modem ignores them.
     */
    @Override
    public String sendFec(String text, Fec how) throws IOException, InterruptedException {
        if (!DragonModem.FEC.allows(how)) {
            throw new IOException("This P4dragon can't send FEC as " + how.label() + ".");
        }
        int mode = DragonModem.unproto(how);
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
                                : "The P4dragon may still be sending. Press Abort. " + reason(failure));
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
                throw new IOException("The P4dragon is still busy.");
            }
            Thread.sleep(ABORT_CHECK_MS);
        }
    }

    private void awaitFec(LinkTracker current) throws IOException, InterruptedException {
        for (long waited = 0; !current.awaitFec(FEC_CHECK_MS); waited += FEC_CHECK_MS) {
            stopIfAborting();
            if (waited >= FEC_START_MS) {
                throw new IOException("The P4dragon didn't start sending FEC.");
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
                    stop(tries);
                    if (goesQuiet()) {
                        return true;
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

    /** See {@link #stop}. */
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
                    stopIfAborting();
                    stop(tries);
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

    // ---- what the P4dragon doesn't have

    @Override
    public boolean transmitInhibited() {
        return false;
    }

    @Override
    public void setTransmitInhibit(boolean on) throws IOException {
        throw new IOException("The P4dragon can't block transmitting.");
    }

    /** Its manual has no commands for one any more. If it does, {@link Setting#REMOTE} keeps other stations out. */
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
            throw new IOException(closed.get() ? "The P4dragon is not connected." : "stopped by Abort.");
        }
    }

    private LinkTracker connected() throws IOException {
        LinkTracker current = tracker;
        if (current == null || !isOpen()) {
            throw new IOException("The P4dragon is not connected.");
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
                throw new IOException("The P4dragon didn't take the text: " + reply.text());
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
