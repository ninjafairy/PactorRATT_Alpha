package com.pactorratt.alpha.app;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.FecSettings;
import com.pactorratt.alpha.config.MacroFile;
import com.pactorratt.alpha.config.SavedFrequency;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemLog;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OnAirSignal;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.onair.OnAirReport;
import com.pactorratt.alpha.onair.OnAirReporter;
import com.pactorratt.alpha.onair.ReportSender;
import com.pactorratt.alpha.onair.ReportServer;
import com.pactorratt.alpha.onair.StatusText;
import com.pactorratt.alpha.radio.Callsign;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.GridSquare;
import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.ui.ConnectionWindow;
import com.pactorratt.alpha.ui.DebugMonitorWindow;
import com.pactorratt.alpha.ui.DebugSettingsDialog;
import com.pactorratt.alpha.ui.MainWindow;
import com.pactorratt.alpha.ui.ModemPromptDialogs;
import com.pactorratt.alpha.ui.ProgramSettingsDialog;
import com.pactorratt.alpha.ui.WindowPlacement;
import com.pactorratt.alpha.util.DebugLog;

import java.awt.Desktop;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Coordinates modes, windows, and the connection to the modem.
 */
public final class AppController {

    private static final String LONGPATH_TITLE_SUFFIX = " via LONGPATH";
    /** What {@link #sendFec} is told that a CQ is. */
    public static final String CQ_ACTION = "CQ";

    private final Path portableRoot;
    private final ConfigStore configStore;
    private final AppConfig config;
    private final DebugLog debugLog;
    private final ModemDrivers modemDrivers;
    private final DriverContext driverContext;
    private final ModemPrompts modemPrompts;
    private final CopyOnWriteArrayList<ToolHost.Watcher> toolWatchers = new CopyOnWriteArrayList<>();
    private final SerialByteListener trafficToTools = (tx, data, off, len) -> {
        byte[] bytes = Arrays.copyOfRange(data, off, off + len);
        for (ToolHost.Watcher watcher : toolWatchers) {
            try {
                watcher.traffic(tx, bytes);
            } catch (RuntimeException ignored) {
            }
        }
    };

    private MainWindow mainWindow;
    private ConnectionWindow listenWindow;
    /** Open Program settings dialog, so a CQ-editor Save can refresh its fields. */
    private ProgramSettingsDialog programSettings;
    private volatile ConnectionWindow activeArqWindow;
    private DebugMonitorWindow debugMonitorWindow;
    /** The last window each of the modem's tools made, open or not. EDT. */
    private final Map<ModemTool, JFrame> toolWindows = new HashMap<>();
    private final Tools toolHost = new Tools();
    private final List<ConnectionWindow> deadArqWindows = new ArrayList<>();

    /** The connected modem, or null. */
    private volatile ModemDriver modem;
    /** What hears {@link #modem}. */
    private volatile ModemEvents modemEvents;
    /** Everything that sends text on a link runs here in order, so nothing overtakes what was typed first. */
    private final ExecutorService arqTxExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "arq-tx");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean tncBusy = new AtomicBoolean(false);
    /** Guards overlapping Listen FEC / End TX. */
    private final AtomicBoolean fecBusy = new AtomicBoolean(false);
    /** Listen changes run here in order, so the last one asked for wins. */
    private final ExecutorService listenExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "listen");
        t.setDaemon(true);
        return t;
    });
    /** One user macro at a time. Its commands and sends share the one modem. */
    private final AtomicBoolean macroBusy = new AtomicBoolean(false);
    private final MacroFile macroFile;
    /** How long closing the program waits for the modem to be let go. */
    private static final long EXIT_WAIT_MS = 6_000;
    /** Guards who has the modem: which connect is running, the connected modem and the retained one. */
    private final Object connection = new Object();
    /** The connect that is running, or null. One that was cancelled isn't here any more. */
    private Attempt attempt;
    /**
     * What lets a modem go: a disconnect, or a connect that was cancelled. That takes a while, because the modem gets its
     * own settings back. Whoever opens one next waits for them.
     */
    private final Set<Thread> lettingGo = ConcurrentHashMap.newKeySet();
    /** A modem that didn't connect, its port left open for a monitor window. */
    private volatile ModemDriver retainedModem;

    private volatile boolean tncConnected;
    /** What the last connected modem said, while its type is selected. Null before that. */
    private volatile FecAbility fecAbility;
    /** What the last connected modem turned out not to have, while its type is selected. */
    private volatile Set<Feature> missingFeatures = Set.of();
    /** The same as the main window shows it. EDT. */
    private Set<Feature> shownMissing = Set.of();
    /** Types nobody has tried yet, that the user agreed to connect to in this run. */
    private final Set<String> agreedToTry = ConcurrentHashMap.newKeySet();
    /** Of the present or last connection, when its modem is one of those. */
    private volatile Path modemLogFile;
    /** Listen-on-start for this launch. Consumed by the first successful TNC connect. */
    private volatile boolean listenOnStartPending;
    /** The station callsign as the modem has it, shown after TNC status. Cleared when not connected. */
    private volatile String tncMycall = "";
    /**
     * TNC → XMIT Inhibit: true while the modem is kept from transmitting. Session-only, never saved. Read from the
     * modem on connect; cleared when not connected.
     */
    private volatile boolean xmitInhibited;
    private AppMode mode = AppMode.IDLE;

    /**
     * Outbound call in progress (no ARQ window yet). Bumped on each new call / cancel /
     * timeout so a stale worker cannot clear a newer attempt.
     */
    private final AtomicInteger callingEpoch = new AtomicInteger(0);
    private volatile boolean calling;
    /** The modem was told to stop this call, and hasn't confirmed it yet. */
    private volatile boolean cancelling;
    private volatile String callingCallsign;
    private Timer callingTimer;
    private final List<String> heardCalls = new ArrayList<>();
    private final List<String> mentionedCalls = new ArrayList<>();
    /** Stations heard being called. Session-only; not persisted. */
    private final List<String> connectCalls = new ArrayList<>();
    /** Last connect-frame tokens (oldest first), cap {@link CallsignLineParser#CONNECT_WINDOW}. */
    private final List<String> connectFrameRecent = new ArrayList<>();

    /** The modem's last known activity, or null until it says. EDT. */
    private LinkState.Activity lastActivity;
    /** Saves a new frequency once it settles, so a turn of the wheel is one write. */
    private final Timer frequencySaveTimer = new Timer(1000, e -> saveFrequencyQuietly());

    /** How long closing the program waits for the last on-air report. */
    private static final long LAST_REPORT_WAIT_MS = 3_000;
    /** Told of everything that an on-air report has in it, whether reports are on or not. EDT. */
    private final OnAirReporter onAir;
    private final ReportSender reportSender;
    /** Reports say that this station isn't really on the air. */
    private final boolean simulated;
    /** The station that the live ARQ window is linked with. EDT. */
    private String linkedCall = "";
    /** Why there are no on-air reports, as the debug log has it, or empty. EDT. */
    private String noReportsWhy = "";

    /** With the real server for on-air reports. */
    public AppController(Path portableRoot, ConfigStore configStore, AppConfig config,
                         ModemDrivers modemDrivers) {
        this(portableRoot, configStore, config, modemDrivers, ReportServer.PUBLIC);
    }

    /**
     * @param configStore the store startup read {@code settings.json} through, so saves keep the
     *                    settings this build doesn't know
     * @param config      the settings startup loaded, after any prompt for missing ones
     * @param modemDrivers the modems to choose from
     * @param reportServer where on-air reports go, when they are on
     */
    public AppController(Path portableRoot, ConfigStore configStore, AppConfig config,
                         ModemDrivers modemDrivers, ReportServer reportServer) {
        this.portableRoot = Objects.requireNonNull(portableRoot);
        this.configStore = Objects.requireNonNull(configStore);
        this.config = Objects.requireNonNull(config);
        this.debugLog = new DebugLog(portableRoot);
        this.debugLog.setEnabled(config.isDebugLogEnabled());
        this.modemDrivers = Objects.requireNonNull(modemDrivers);
        this.driverContext = new DriverContext(debugLog, configStore.configDir(), modemDrivers.comPorts(),
                trafficToTools, this::noteInDebugMonitor);
        this.modemPrompts = new ModemPromptDialogs(this::mainWindow);
        this.macroFile = new MacroFile(configStore.configDir(), modemType().macroHelp());
        this.tncConnected = false;
        frequencySaveTimer.setRepeats(false);
        this.simulated = reportServer.simulated();
        this.reportSender = new ReportSender(reportServer.address(), "PactorRATT/" + BuildInfo.displayBuild(), debugLog::info);
        this.onAir = new OnAirReporter(this::onAirReport, reportSender::send);
        if (prepareStationId()) {
            saveQuietly("the station ID");
        }
        loadMonitorLists();
        prepareModemFiles();
        try {
            macroFile.ensureFile();
        } catch (IOException e) {
            debugLog.info("Could not create macros.ini: " + e.getMessage());
        }
    }

    private void prepareModemFiles() {
        try {
            modemType().prepareFiles(configStore.configDir());
        } catch (IOException e) {
            debugLog.info("Could not create the modem's own files: " + e.getMessage());
        }
    }

    // ---- the selected modem

    /** What is known about the selected modem, connected or not. It only changes while disconnected. */
    public ModemType modemType() {
        return modemDrivers.type(config.getModem());
    }

    /** Every modem to choose from. */
    public List<ModemType> modemTypes() {
        return modemDrivers.types();
    }

    public boolean hasFeature(Feature feature) {
        return modemType().features().contains(feature) && !missingFeatures.contains(feature);
    }

    public boolean hasFec() {
        return fec().any();
    }

    /** How the modem can send FEC. Before one has connected, what is sure for any of its type. */
    public FecAbility fec() {
        FecAbility told = fecAbility;
        return told == null ? modemType().fec() : told;
    }

    /** The FEC window's custom FEC, kept for each modem. */
    public Fec customFec() {
        return fec().customFrom(fecSetting(FecSettings.CUSTOM));
    }

    public void saveCustomFec(Fec own) {
        config.modemOptions(config.getModem()).set(FecSettings.CUSTOM, own.saved());
        saveConfig();
    }

    /** What the CQ editor has picked: a name out of {@link #fec}, or empty when it never was. */
    public String cqFecPicked() {
        return fecSetting(FecSettings.CQ_MODE);
    }

    public Fec customCqFec() {
        return fec().customFrom(fecSetting(FecSettings.CQ_CUSTOM));
    }

    /** How a CQ goes out. The standard way when this modem can't do what was picked. */
    public Fec cqFec() {
        return fec().picked(cqFecPicked(), customCqFec());
    }

    private String fecSetting(ModemOption<String> setting) {
        return config.modemOptions(config.getModem()).get(setting);
    }

    /**
     * A button's tip: what it does, then how this modem does it.
     *
     * @param plain what it does, without a period
     * @param more  whole sentences to end with; may be empty
     */
    public String tip(String plain, ModemAction action, String more) {
        String how = modemType().how(action);
        return plain + (how.isEmpty() ? "" : " (" + how + ")") + (more.isEmpty() ? "" : ". " + more);
    }

    /**
     * Saves what the Modem settings changed. EDT.
     *
     * @param before     the modem that was selected
     * @param reconnects true when what changed is how the modem is reached, which ends a connection
     */
    public void modemSettingsChanged(String before, boolean reconnects) {
        saveConfig();
        if (reconnects && (tncConnected || isTncBusy())) {
            disconnectTnc();
        }
        if (before.equals(config.getModem())) {
            return;
        }
        // Nothing of the other modem's stays on screen, and its port isn't kept open.
        fecAbility = null;
        missingFeatures = Set.of();
        shownMissing = Set.of();
        toolWindows.values().forEach(Window::dispose);
        toolWindows.clear();
        letGo("modem-changed", false, takeRetained());
        prepareModemFiles();
        if (debugMonitorWindow != null) {
            debugMonitorWindow.applyModem();
        }
        if (mainWindow != null) {
            mainWindow.applyModem();
        }
        applyModemToChats();
    }

    private void applyModemToChats() {
        List<ConnectionWindow> chats = new ArrayList<>(deadArqWindows);
        chats.add(listenWindow);
        chats.add(activeArqWindow);
        for (ConnectionWindow chat : chats) {
            if (chat != null) {
                chat.applyModem();
            }
        }
    }

    private void loadMonitorLists() {
        heardCalls.clear();
        mentionedCalls.clear();
        String own = bareCallsign();
        for (String call : configStore.loadMonitorList(configStore.heardFile())) {
            if (!call.equals(own)) {
                heardCalls.add(call);
            }
        }
        for (String call : configStore.loadMonitorList(configStore.mentionedFile())) {
            if (!call.equals(own)) {
                mentionedCalls.add(call);
            }
        }
    }

    public List<String> heardCalls() {
        return List.copyOf(heardCalls);
    }

    public List<String> mentionedCalls() {
        return List.copyOf(mentionedCalls);
    }

    public List<String> connectCalls() {
        return List.copyOf(connectCalls);
    }

    public void clearHeardList() {
        if (heardCalls.isEmpty()) {
            return;
        }
        heardCalls.clear();
        persistMonitorLists();
        if (mainWindow != null) {
            mainWindow.refreshMonitorLists();
        }
    }

    public void clearMentionedList() {
        if (mentionedCalls.isEmpty()) {
            return;
        }
        mentionedCalls.clear();
        persistMonitorLists();
        if (mainWindow != null) {
            mainWindow.refreshMonitorLists();
        }
    }

    public void clearHeardCall(String call) {
        if (removeMonitorCall(heardCalls, call)) {
            persistMonitorLists();
            if (mainWindow != null) {
                mainWindow.refreshMonitorLists();
            }
        }
    }

    public void clearMentionedCall(String call) {
        if (removeMonitorCall(mentionedCalls, call)) {
            persistMonitorLists();
            if (mainWindow != null) {
                mainWindow.refreshMonitorLists();
            }
        }
    }

    public void clearConnectList() {
        if (connectCalls.isEmpty() && connectFrameRecent.isEmpty()) {
            return;
        }
        connectCalls.clear();
        connectFrameRecent.clear();
        if (mainWindow != null) {
            mainWindow.refreshMonitorLists();
        }
    }

    public void clearConnectCall(String call) {
        if (removeMonitorCall(connectCalls, call)) {
            if (mainWindow != null) {
                mainWindow.refreshMonitorLists();
            }
        }
    }

    /** Null when {@code call} is not in the buddy list. */
    public Buddy findBuddy(String call) {
        String u = normalizeListCall(call);
        if (u.isEmpty()) {
            return null;
        }
        try {
            for (Buddy buddy : configStore.loadBuddyList()) {
                if (u.equals(buddy.callsign())) {
                    return buddy;
                }
            }
        } catch (IOException e) {
            debugLog.info("Could not read the buddies: " + e);
        }
        return null;
    }

    /**
     * Insert a new buddy at the top, or update an existing callsign's name and note in place.
     * @return a warning to keep the dialog open, or null when saved
     */
    public String saveBuddy(String call, String name, String note) {
        if (call != null && call.indexOf('|') >= 0) {
            return "Callsign cannot contain |.";
        }
        String u = normalizeListCall(call);
        if (u.isEmpty()) {
            return "Enter a callsign.";
        }
        if (u.indexOf('\n') >= 0 || u.indexOf('\r') >= 0) {
            return "Callsign cannot contain a line break.";
        }
        String nameError = Buddy.nameError(name);
        if (nameError != null) {
            return nameError;
        }
        String noteError = Buddy.noteError(note);
        if (noteError != null) {
            return noteError;
        }
        String cleanName = name == null ? "" : name.trim();
        String cleanNote = note == null ? "" : note.trim();
        try {
            configStore.ensureBuddiesFile();
            List<Buddy> buddies = configStore.loadBuddyList();
            int index = -1;
            for (int i = 0; i < buddies.size(); i++) {
                if (u.equals(buddies.get(i).callsign())) {
                    index = i;
                    break;
                }
            }
            Buddy saved = new Buddy(u, cleanName, cleanNote);
            if (index >= 0) {
                buddies.set(index, saved);
            } else {
                buddies.add(0, saved);
            }
            configStore.saveBuddyList(buddies);
            if (mainWindow != null) {
                mainWindow.refreshBuddies();
            }
            return null;
        } catch (IOException e) {
            debugLog.info("Could not save buddy: " + e);
            return "Not saved: buddies.json can't be read or written. The file was left as it is.";
        }
    }

    public void moveBuddyToTop(String call) {
        String u = normalizeListCall(call);
        if (u.isEmpty()) {
            return;
        }
        try {
            List<Buddy> buddies = configStore.loadBuddyList();
            int index = -1;
            for (int i = 0; i < buddies.size(); i++) {
                if (u.equals(buddies.get(i).callsign())) {
                    index = i;
                    break;
                }
            }
            if (index < 0) {
                return;
            }
            Buddy buddy = buddies.remove(index);
            buddies.add(0, buddy);
            configStore.saveBuddyList(buddies);
            if (mainWindow != null) {
                mainWindow.refreshBuddies();
            }
        } catch (IOException e) {
            debugLog.info("Could not move buddy: " + e.getMessage());
        }
    }

    public void removeBuddy(String call) {
        String u = normalizeListCall(call);
        if (u.isEmpty()) {
            return;
        }
        try {
            List<Buddy> buddies = configStore.loadBuddyList();
            if (!buddies.removeIf(buddy -> u.equals(buddy.callsign()))) {
                return;
            }
            configStore.saveBuddyList(buddies);
            if (mainWindow != null) {
                mainWindow.refreshBuddies();
            }
        } catch (IOException e) {
            debugLog.info("Could not remove buddy: " + e.getMessage());
        }
    }

    private boolean removeMonitorCall(List<String> list, String call) {
        String u = normalizeListCall(call);
        return !u.isEmpty() && list.remove(u);
    }

    private static String normalizeListCall(String call) {
        return call == null ? "" : call.trim().toUpperCase(Locale.ROOT);
    }

    /** The saved Pactor callsign, or while connected what the modem made of it. Empty when none is saved. */
    private String ownCallsign() {
        String own = config.getPactorCallsign();
        if (own == null || own.isBlank()) {
            return "";
        }
        String used = tncMycall;
        return (used == null || used.isBlank() ? own : used).trim().toUpperCase(Locale.ROOT);
    }

    /** {@link #ownCallsign} without {@code /P} and the like: what logs and lists go by. */
    public String bareCallsign() {
        return Callsign.bare(ownCallsign());
    }

    /** The modems the user's callsigns have to suit: the selected one, or all until one was set up. */
    public List<ModemType> callsignModems() {
        return modemDrivers.usersOrAll(config.getModem(), config.modemOptions(config.getModem()));
    }

    /** Tells the user when the saved callsigns don't suit the modem. EDT. @return true when they do */
    public boolean checkCallsigns(Component over) {
        String problem = config.ownCalls().problem(callsignModems());
        if (problem == null) {
            return true;
        }
        JOptionPane.showMessageDialog(over, problem + "\n\nChange it under Settings → Program before you connect.",
                "Callsign", JOptionPane.WARNING_MESSAGE);
        return false;
    }

    private DebugSettingsDialog debugSettingsDialog;

    /** Modeless Dev Tools window. Re-focuses the existing one. */
    public void openDebugSettings(Window owner) {
        runOnEdt(() -> {
            if (debugSettingsDialog == null || !debugSettingsDialog.isDisplayable()) {
                debugSettingsDialog = new DebugSettingsDialog(owner, this);
                debugSettingsDialog.setVisible(true);
            } else {
                debugSettingsDialog.toFront();
            }
        });
    }

    // ---- the Debug Monitor and the modem's own tools

    public void openDebugMonitor() {
        runOnEdt(() -> {
            if (isOpen(debugMonitorWindow)) {
                debugMonitorWindow.toFront();
                return;
            }
            debugMonitorWindow = new DebugMonitorWindow(this);
            closeRetainedAfter(debugMonitorWindow);
            debugMonitorWindow.setVisible(true);
        });
    }

    /** Opens the tool's window, or brings back the one that is open. */
    public void openTool(ModemTool tool) {
        runOnEdt(() -> {
            JFrame open = toolWindows.get(tool);
            if (isOpen(open)) {
                open.toFront();
                return;
            }
            JFrame made = tool.open().apply(toolHost);
            if (made != null) {
                toolWindows.put(tool, made);
                closeRetainedAfter(made);
                made.setVisible(true);
            }
        });
    }

    /** What the tool windows, the modem's and the Debug Monitor, can see of the connection. */
    public ToolHost toolHost() {
        return toolHost;
    }

    private ModemDriver connectedOrRetained() {
        ModemDriver connected = modem;
        return connected == null ? retainedModem : connected;
    }

    private final class Tools implements ToolHost {

        @Override
        public ModemDriver modem() {
            return ModemLog.itself(connectedOrRetained());
        }

        @Override
        public boolean connected() {
            return tncConnected;
        }

        @Override
        public Runnable watch(Watcher watcher) {
            toolWatchers.add(watcher);
            return () -> toolWatchers.remove(watcher);
        }

        @Override
        public ModemPrompts prompts() {
            return modemPrompts;
        }

        @Override
        public DebugLog debugLog() {
            return debugLog;
        }
    }

    private void tellTools(Consumer<ToolHost.Watcher> news) {
        runOnEdt(() -> toolWatchers.forEach(news));
    }

    private static boolean isOpen(JFrame window) {
        return window != null && window.isDisplayable();
    }

    /** A window that shows traffic keeps the port open after a failed connect. The last one to close lets it go. */
    private void closeRetainedAfter(JFrame window) {
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (!tncConnected && !isAnyMonitorOpen()) {
                    closeRetainedDebugSession();
                }
            }
        });
    }

    private boolean isAnyMonitorOpen() {
        return isOpen(debugMonitorWindow) || toolWindows.entrySet().stream()
                .anyMatch(tool -> tool.getKey().showsTraffic() && isOpen(tool.getValue()));
    }

    private void closeRetainedDebugSession() {
        ModemDriver retained = takeRetained();
        if (retained != null) {
            letGo("monitor-closed", false, retained);
            debugLog.info("Closed the connection after the last monitor window closed");
        }
    }

    /** The caller closes it, off the EDT. */
    private ModemDriver takeRetained() {
        synchronized (connection) {
            ModemDriver retained = retainedModem;
            retainedModem = null;
            return retained;
        }
    }

    /** Closes them in the background. The next connect waits for that. */
    private void letGo(String name, boolean programExit, ModemDriver... modems) {
        Thread closer = new Thread(() -> {
            for (ModemDriver closing : modems) {
                closeModem(closing, programExit);
            }
        }, name);
        closer.setDaemon(!programExit);
        closer.start();
        lettingGo.add(closer);
    }

    /** Until every modem that was let go has its own settings back and its port is free. Not on the EDT. */
    private void awaitLetGo() throws InterruptedException {
        for (Thread closing : lettingGo) {
            if (closing.isAlive()) {
                debugLog.info("Waiting for the last connection to end (" + closing.getName() + ")");
                closing.join();
            }
            lettingGo.remove(closing);
        }
    }

    private static void closeModem(ModemDriver closing, boolean programExit) {
        if (closing != null) {
            closing.close(programExit);
        }
    }

    /** Forgets the connected modem and stops hearing it. The caller closes it, off the EDT. */
    private ModemDriver releaseModem() {
        synchronized (connection) {
            ModemDriver released = modem;
            ModemEvents events = modemEvents;
            if (events != null) {
                events.release();
            }
            modem = null;
            return released;
        }
    }

    /** Explains traffic that nothing on screen caused. */
    private void noteInDebugMonitor(String note) {
        runOnEdt(() -> {
            if (isOpen(debugMonitorWindow)) {
                debugMonitorWindow.appendNote(note);
            }
        });
    }

    /** Asks the modem what it is doing. Off the EDT. */
    private LinkState readLinkState() throws IOException, InterruptedException {
        ModemDriver asked = modem;
        if (asked == null) {
            throw new IOException("TNC not connected.");
        }
        return asked.linkState();
    }

    public Path portableRoot() {
        return portableRoot;
    }

    public ConfigStore configStore() {
        return configStore;
    }

    public AppConfig config() {
        return config;
    }

    public DebugLog debugLog() {
        return debugLog;
    }

    public boolean isTncConnected() {
        return tncConnected;
    }

    /** The station callsign as the modem has it, or empty when the TNC is not connected. */
    public String tncMycall() {
        return tncMycall == null ? "" : tncMycall;
    }

    public boolean isTncBusy() {
        return tncBusy.get();
    }

    /** True while the modem is kept from transmitting. False when not connected. */
    public boolean isXmitInhibited() {
        return xmitInhibited;
    }

    /**
     * Sends a command typed in the Debug Monitor. {@code onDone} runs on the EDT with null when it went
     * out, or why it didn't.
     */
    public void sendTyped(List<String> typed, Consumer<String> onDone) {
        ModemDriver asked = connectedOrRetained();
        if (asked == null || !asked.isOpen()) {
            onDone.accept("No open TNC connection.");
            return;
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> asked.sendTyped(typed));
            runOnEdt(() -> onDone.accept(failure));
        }, "typed-command");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * TNC → XMIT Inhibit. Connected only. On failure the state is unchanged and an error dialog is
     * shown; either way the main and FEC windows are refreshed so the menu checkbox, Begin ARQ, Send
     * FEC, and CQ match {@link #isXmitInhibited()}.
     */
    public void setXmitInhibit(boolean inhibit) {
        ModemDriver asked = modem;
        if (!tncConnected || asked == null) {
            runOnEdt(() -> {
                if (mainWindow != null) {
                    mainWindow.refreshConnectionState();
                }
            });
            return;
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> asked.setTransmitInhibit(inhibit));
            if (failure == null) {
                xmitInhibited = inhibit;
            } else {
                debugLog.info("XMIT inhibit " + (inhibit ? "on" : "off") + " failed: " + failure);
            }
            runOnEdt(() -> {
                if (mainWindow != null) {
                    mainWindow.refreshConnectionState();
                }
                refreshFecControlLocks();
                if (failure != null) {
                    JOptionPane.showMessageDialog(mainWindow,
                            "Could not set XMIT Inhibit:\n" + failure,
                            "XMIT Inhibit",
                            JOptionPane.ERROR_MESSAGE);
                }
            });
        }, "xmit-inhibit-set");
        worker.setDaemon(true);
        worker.start();
    }

    @FunctionalInterface
    private interface ModemStep {
        void run() throws IOException, InterruptedException;
    }

    /** @return why it failed, or null when it didn't */
    private static String attempt(ModemStep step) {
        try {
            step.run();
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "interrupted.";
        } catch (IOException e) {
            return reason(e);
        }
    }

    /** @param stillSending set when the modem couldn't be stopped either */
    private static String attempt(ModemStep step, boolean[] stillSending) {
        return attempt(() -> {
            try {
                step.run();
            } catch (ModemDriver.StillSending e) {
                stillSending[0] = true;
                throw e;
            }
        });
    }

    private static String reason(IOException e) {
        return e.getMessage() == null ? "the connection to the TNC failed." : e.getMessage();
    }

    /**
     * Whether the modem's own mailbox is on, which could answer calls by itself. {@code callback} runs
     * on the EDT, with null when that can't be told.
     */
    public void queryMailbox(Consumer<Boolean> callback) {
        Objects.requireNonNull(callback, "callback");
        ModemDriver asked = modem;
        if (asked == null || !hasFeature(Feature.MAILBOX)) {
            Boolean known = asked == null ? null : Boolean.FALSE;
            runOnEdt(() -> callback.accept(known));
            return;
        }
        Thread worker = new Thread(() -> {
            Boolean[] on = {null};
            String failure = attempt(() -> on[0] = asked.mailboxOn());
            if (failure != null) {
                debugLog.info("Mailbox query failed: " + failure);
            }
            runOnEdt(() -> callback.accept(on[0]));
        }, "mailbox-query");
        worker.setDaemon(true);
        worker.start();
    }

    /** {@code onDone} runs on the EDT with null on success, or an error string. */
    public void turnMailboxOff(Consumer<String> onDone) {
        Objects.requireNonNull(onDone, "onDone");
        ModemDriver asked = modem;
        if (asked == null) {
            runOnEdt(() -> onDone.accept("TNC not connected."));
            return;
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(asked::turnMailboxOff);
            runOnEdt(() -> onDone.accept(failure));
        }, "mailbox-off");
        worker.setDaemon(true);
        worker.start();
    }

    /** Disc. when finished — Compose, then App TX, then disconnect once the modem has sent it all. */
    public void arqDiscAfterTxClear(ConnectionWindow window) {
        if (window == null || window.kind() != ConnectionWindow.Kind.ARQ || !window.isSessionActive()) {
            return;
        }
        String name = "Disc. when finished";
        runArqAction(window, name, true, null, null, asked -> {
            String compose = sendComposeFirst(asked, window);
            String pending = drainAppTxOnEdt(window);
            String detail = asked.sendThenDisconnect(pending);
            return sent(name, compose, pending.isBlank() ? "" : "App TX", detail) + ".";
        });
    }

    /** Close-dialog Disconnect: drops unsent text, signs off with {@code de CALL SK}, and disconnects. */
    public void arqCloseDisconnect(ConnectionWindow window) {
        if (window == null || window.kind() != ConnectionWindow.Kind.ARQ || !window.isSessionActive()) {
            return;
        }
        String signoff = closeSignoffText();
        runArqAction(window, "Disconnect", true, null, null, asked -> {
            String detail = asked.disconnectNow(signoff);
            runOnEdt(() -> paintCannedIfPresent(window, signoff));
            return sent("Disconnect", detail) + ".";
        });
    }

    /** The Pactor callsign, or the modem's own when none is saved. */
    private String closeSignoffText() {
        String call = ownCallsign();
        if (call.isEmpty() && tncMycall != null) {
            call = tncMycall.trim().toUpperCase(Locale.ROOT);
        }
        return call.isEmpty() ? "de SK" : "de " + call + " SK";
    }

    /** Disconnect now — drops unsent text and disconnects. */
    public void arqDisconnectNow(ConnectionWindow window) {
        runArqAction(window, "Disconnect now", false, null, null,
                asked -> sent("Disconnect now", asked.disconnectNow("")) + ".");
    }

    /** Emergency Disconnect. Always clickable, whichever end is sending. */
    public void arqEmergencyDisconnect(ConnectionWindow window) {
        if (window == null || window.kind() != ConnectionWindow.Kind.ARQ) {
            return;
        }
        runArqAction(window, "Disconnect", false, null, null,
                asked -> sent("Disconnect", asked.disconnectNow("")) + ".");
    }

    /**
     * Dump traffic &amp; CHO NOW! — drops unsent text and hands the link over.
     * Locks Controls (except Abort, Seize, and Save transcript) until ISS again.
     */
    public void arqHandoverNow(ConnectionWindow window) {
        String name = "Dump traffic & CHO NOW!";
        if (!readyForChangeover(window, name)) {
            return;
        }
        runArqAction(window, name, false, null, window::unlockHandoverControls,
                asked -> sent(name, asked.changeoverNow()) + "; controls locked until ISS again.");
    }

    /** Locks the controls for a changeover. Says why and returns false when there can't be one now. */
    private boolean readyForChangeover(ConnectionWindow window, String name) {
        if (window == null || window.kind() != ConnectionWindow.Kind.ARQ || !window.isSessionActive()) {
            return false;
        }
        if (!window.isIss()) {
            noticeWindow(window, name + " — not ISS (use Seize to take the link).");
            return false;
        }
        if (!window.lockHandoverControls()) {
            noticeWindow(window, name + " — handover already pending.");
            return false;
        }
        return true;
    }

    /**
     * CHO after traffic — hands the link over once the modem has sent what it has. Doesn't flush App TX.
     * Locks Controls until ISS again. Refuses unless ISS.
     */
    public void arqHoAfterTxClear(ConnectionWindow window) {
        String name = "CHO after traffic";
        if (!readyForChangeover(window, name)) {
            return;
        }
        runArqAction(window, name, true, null, window::unlockHandoverControls, asked -> {
            String compose = sendComposeFirst(asked, window);
            return sent(name, compose, asked.sendThenChangeover(""))
                    + "; controls locked, typed text queued until ISS again.";
        });
    }

    /** Seize — takes the link while the other station is sending. */
    public void arqSeize(ConnectionWindow window) {
        runArqAction(window, "Seize", false, null, null, asked -> sent("Seize", asked.seize()) + ".");
    }

    /**
     * The modem is told to drop the link until it does, for up to 10 tries.
     * {@code onSuccess} runs on the EDT once it has, or immediately
     * when there is nothing to abort. Ten failures paint the banner and run {@code onFailure}
     * without marking the link dead. An interrupt runs {@code onFailure} and does not paint
     * the banner.
     */
    public void arqAbort(ConnectionWindow window, Runnable onSuccess, Runnable onFailure) {
        Runnable finished = () -> {
            if (onSuccess != null) {
                onSuccess.run();
            }
        };
        Runnable failed = () -> {
            if (onFailure != null) {
                onFailure.run();
            }
        };
        if (window == null || window.kind() != ConnectionWindow.Kind.ARQ) {
            runOnEdt(finished);
            return;
        }
        if (!window.isSessionActive()) {
            runOnEdt(finished);
            return;
        }
        if (!tncConnected) {
            runOnEdt(() -> {
                noticeArq(window, "Abort — TNC not connected; closing ARQ window.");
                markArqDead(window);
                finished.run();
            });
            return;
        }
        startAbortWorker(window, false, finished, failed);
    }

    /**
     * Two-press abort from the ARQ or FEC control button.
     * Success paints the green and red transcript lines, and an ARQ link that is still the active window
     * is marked dead.
     * Failure paints the banner and leave the link up. {@code onDone} runs on the EDT
     * after success, the banner, or an interrupt so the button can return to faint Abort.
     */
    public void confirmLinkAbort(ConnectionWindow window, Runnable onDone) {
        Runnable finished = () -> {
            if (onDone != null) {
                onDone.run();
            }
        };
        if (window == null) {
            runOnEdt(finished);
            return;
        }
        boolean fec = window.kind() == ConnectionWindow.Kind.LISTEN;
        boolean arq = window.kind() == ConnectionWindow.Kind.ARQ;
        if (!fec && !arq) {
            runOnEdt(finished);
            return;
        }
        if (fec && hasActiveArq()) {
            runOnEdt(() -> {
                noticeWindow(window, "Abort — unavailable while ARQ is up.");
                finished.run();
            });
            return;
        }
        if (arq && !window.isSessionActive()) {
            runOnEdt(() -> {
                noticeWindow(window, "Abort — TNC not connected.");
                finished.run();
            });
            return;
        }
        if (!tncConnected) {
            runOnEdt(() -> {
                noticeWindow(window, "Abort — TNC not connected.");
                finished.run();
            });
            return;
        }
        startAbortWorker(window, fec, finished, finished);
    }

    /** Shared by the close dialog, the exit dialog and both control buttons. */
    private void startAbortWorker(ConnectionWindow window, boolean fec, Runnable onSuccess, Runnable onFailure) {
        ModemDriver asked = modem;
        if (asked == null) {
            abortInterrupted(window, onFailure);
            return;
        }
        ModemDriver.AbortProgress progress = new ModemDriver.AbortProgress() {
            @Override
            public void attempted() {
                runOnEdt(window::paintAbortAttempted);
            }

            @Override
            public void retrying() {
                runOnEdt(window::paintAbortRetrying);
            }
        };
        Thread worker = new Thread(() -> {
            try {
                boolean down = asked.abort(
                        fec ? ModemDriver.AbortWhat.FEC : ModemDriver.AbortWhat.LINK, progress);
                runOnEdt(() -> {
                    if (!down) {
                        window.paintAbortFailureBanner();
                        onFailure.run();
                        return;
                    }
                    window.paintAbortSuccessful();
                    window.paintAbortSequenceComplete();
                    markArqDead(window);
                    onSuccess.run();
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                abortInterrupted(window, onFailure);
            }
        }, fec ? "fec-abort" : "arq-abort");
        worker.setDaemon(true);
        worker.start();
    }

    private void abortInterrupted(ConnectionWindow window, Runnable onFailure) {
        debugLog.info("Abort sequence interrupted");
        runOnEdt(() -> {
            noticeWindow(window, "Abort — interrupted.");
            if (onFailure != null) {
                onFailure.run();
            }
        });
    }

    /**
     * Exit-path graceful disconnect. Does not mark the window dead — wait for the link to end, or abort.
     */
    public void beginExitGracefulDisconnect(ConnectionWindow window) {
        ModemDriver asked = modem;
        if (window == null || window.kind() != ConnectionWindow.Kind.ARQ || !window.isSessionActive()
                || asked == null) {
            return;
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> debugLog.info("Exit disconnect — sent " + asked.disconnectNow("")));
            if (failure != null) {
                debugLog.info("Exit disconnect failed: " + failure);
            }
        }, "arq-exit-disc");
        worker.setDaemon(true);
        worker.start();
    }

    /** Canned CHO — canned handover text, then the changeover. Locks controls until ISS again. */
    public void arqHoWithText(ConnectionWindow window) {
        String name = "Canned CHO";
        if (!readyForChangeover(window, name)) {
            return;
        }
        String canned = config.getCannedHandoverText();
        boolean composeFirst = config.isSendAllOnCho() && window.hasComposeText();
        runArqAction(window, name, true, composeFirst ? null : () -> paintCannedIfPresent(window, canned),
                window::unlockHandoverControls, asked -> {
                    String compose = sendComposeFirst(asked, window);
                    if (composeFirst) {
                        onEdt(() -> paintCannedIfPresent(window, canned));
                    }
                    return sent(name, compose, canned.isEmpty() ? "" : "canned text",
                            asked.sendThenChangeover(canned)) + "; controls locked until ISS again.";
                });
    }

    /** Canned text disc. — canned disconnect text, then disconnect. */
    public void arqDiscWithText(ConnectionWindow window) {
        String name = "Canned text disc.";
        String canned = config.getCannedDisconnectText();
        boolean composeFirst = config.isSendAllOnCho() && window != null && window.hasComposeText();
        runArqAction(window, name, true, composeFirst ? null : () -> paintCannedIfPresent(window, canned),
                null, asked -> {
                    String compose = sendComposeFirst(asked, window);
                    if (composeFirst) {
                        onEdt(() -> paintCannedIfPresent(window, canned));
                    }
                    return sent(name, compose, canned.isEmpty() ? "" : "canned text",
                            asked.sendThenDisconnect(canned)) + ".";
                });
    }

    /** ISS flush / commit. */
    public void sendOutboundChat(ConnectionWindow window, String text) {
        if (window == null || text == null || text.isEmpty()) {
            return;
        }
        ModemDriver asked = modem;
        if (!tncConnected || asked == null) {
            noticeWindow(window, "ISS outbound — TNC not connected (transcript only).");
            return;
        }
        arqTxExecutor.execute(() -> {
            String[] detail = {""};
            String failure = attempt(() -> detail[0] = asked.sendText(text));
            if (failure != null) {
                debugLog.info("ISS outbound failed: " + failure);
            }
            runOnEdt(() -> noticeWindow(window, "ISS outbound — "
                    + (failure == null ? "sent " + detail[0] + " to TNC." : failure)));
        });
    }

    public List<MacroFile.Macro> loadMacros() {
        try {
            return macroFile.load();
        } catch (IOException e) {
            debugLog.info("Could not read macros.ini: " + e.getMessage());
            return List.of();
        }
    }

    /**
     * @param originalName null when creating; the existing group name when editing
     * @return an error message, or null after the file is written and open bars are reloaded
     */
    public String saveMacro(String originalName, String newName, String body) {
        try {
            List<MacroFile.Macro> existing = macroFile.load();
            String nameErr = MacroFile.nameError(newName, existing, originalName);
            if (nameErr != null) {
                return nameErr;
            }
            String bodyErr = MacroFile.bodyError(body);
            if (bodyErr != null) {
                return bodyErr;
            }
            String name = newName.trim();
            List<String> lines = MacroFile.linesFromEditor(body);
            if (originalName == null) {
                macroFile.add(name, lines);
            } else {
                macroFile.replace(originalName, name, lines);
            }
            refreshMacroBars();
            return null;
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "Could not save macros." : e.getMessage();
            debugLog.info("Could not save macros.ini: " + msg);
            return msg;
        }
    }

    /** @return an error message, or null after the group is removed and open bars are reloaded */
    public String deleteMacro(String name) {
        try {
            macroFile.delete(name);
            refreshMacroBars();
            return null;
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "Could not delete macro." : e.getMessage();
            debugLog.info("Could not delete macro: " + msg);
            return msg;
        }
    }

    private void refreshMacroBars() {
        runOnEdt(() -> {
            if (listenWindow != null && listenWindow.isDisplayable()) {
                listenWindow.reloadMacros();
            }
            if (activeArqWindow != null && activeArqWindow.isDisplayable()) {
                activeArqWindow.reloadMacros();
            }
            for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
                if (w != null && w.isDisplayable()) {
                    w.reloadMacros();
                }
            }
        });
    }

    /** Monospaced chat size on every open Listen and ARQ window. EDT-safe. */
    public void applyChatFont() {
        runOnEdt(() -> {
            if (listenWindow != null && listenWindow.isDisplayable()) {
                listenWindow.applyTextSize();
            }
            if (activeArqWindow != null && activeArqWindow.isDisplayable()) {
                activeArqWindow.applyTextSize();
            }
            for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
                if (w != null && w.isDisplayable()) {
                    w.applyTextSize();
                }
            }
        });
    }

    /** Enables or disables Log QSO on every open FEC and ARQ window. EDT-safe. */
    public void refreshLogQsoButtons() {
        runOnEdt(() -> {
            if (listenWindow != null && listenWindow.isDisplayable()) {
                listenWindow.refreshLogQsoButton();
            }
            if (activeArqWindow != null && activeArqWindow.isDisplayable()) {
                activeArqWindow.refreshLogQsoButton();
            }
            for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
                if (w != null && w.isDisplayable()) {
                    w.refreshLogQsoButton();
                }
            }
        });
    }

    /**
     * Recolor transcript runs that still use the previous outgoing or incoming color.
     * EDT-safe.
     */
    public void applyChatColors(Color previousOutgoing, Color previousIncoming) {
        runOnEdt(() -> {
            if (listenWindow != null && listenWindow.isDisplayable()) {
                listenWindow.applyTranscriptColors(previousOutgoing, previousIncoming);
            }
            if (activeArqWindow != null && activeArqWindow.isDisplayable()) {
                activeArqWindow.applyTranscriptColors(previousOutgoing, previousIncoming);
            }
            for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
                if (w != null && w.isDisplayable()) {
                    w.applyTranscriptColors(previousOutgoing, previousIncoming);
                }
            }
        });
    }

    /**
     * Run one macro top to bottom on a background thread. Compose edits hop to the UI thread.
     * A send that actually transmits, and every command to the modem, finishes before the next line.
     * One that fails, that the modem doesn't take, or that has no TNC to go to stops the rest.
     */
    public void runMacro(ConnectionWindow window, MacroFile.Macro macro) {
        if (window == null || macro == null) {
            return;
        }
        String name = macro.name();
        if (!window.isSessionActive()) {
            window.showNotice(name + " — session is not active.");
            return;
        }
        if (tncBusy.get()) {
            window.showNotice(name + " — TNC connect in progress.");
            return;
        }
        if (fecBusy.get()) {
            window.showNotice(name + " — FEC send in progress.");
            return;
        }
        if (!macroBusy.compareAndSet(false, true)) {
            window.showNotice(name + " — already running.");
            return;
        }
        List<String> lines = macro.lines();
        String threadName = "macro-" + name.replaceAll("[^A-Za-z0-9._-]+", "-");
        if (threadName.length() > 48) {
            threadName = threadName.substring(0, 48);
        }
        Thread worker = new Thread(() -> {
            try {
                runMacroLines(window, name, lines);
            } finally {
                macroBusy.set(false);
            }
        }, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    private void runMacroLines(ConnectionWindow window, String name, List<String> lines) {
        try {
            for (String line : lines) {
                if (!window.isSessionActive()) {
                    noticeWindowLater(window, name + " — session is not active.");
                    return;
                }
                if (line.startsWith(">>") || line.startsWith("\\\\")) {
                    if (!appendMacroLine(window, line.substring(1))) {
                        noticeWindowLater(window, name + " — session is not active.");
                        return;
                    }
                } else if (line.startsWith(">")) {
                    ConnectionWindow.MacroSendStage staged = stageMacroSend(window, line.substring(1));
                    if (staged.inactive()) {
                        noticeWindowLater(window, name + " — session is not active.");
                        return;
                    }
                    if (staged.transmit() != null) {
                        sendMacroOutbound(staged.transmit());
                    }
                } else if (line.startsWith("\\")) {
                    sendMacroCommand(line.substring(1).trim());
                } else if (!appendMacroLine(window, line)) {
                    noticeWindowLater(window, name + " — session is not active.");
                    return;
                }
            }
            noticeWindowLater(window, name + " — done.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            debugLog.info("Macro " + name + " interrupted");
            noticeWindowLater(window, name + " — interrupted.");
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "failed" : e.getMessage();
            debugLog.info("Macro " + name + " failed: " + msg);
            noticeWindowLater(window, name + " — " + msg);
        }
    }

    private boolean appendMacroLine(ConnectionWindow window, String text)
            throws InterruptedException, IOException {
        AtomicBoolean ok = new AtomicBoolean();
        onEdt(() -> ok.set(window.appendMacroComposeLine(text)));
        return ok.get();
    }

    private ConnectionWindow.MacroSendStage stageMacroSend(ConnectionWindow window, String text)
            throws InterruptedException, IOException {
        AtomicReference<ConnectionWindow.MacroSendStage> staged = new AtomicReference<>();
        onEdt(() -> staged.set(window.stageMacroSendLine(text)));
        return staged.get();
    }

    private void onEdt(Runnable action) throws InterruptedException, IOException {
        try {
            SwingUtilities.invokeAndWait(action);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            String msg = cause.getMessage() == null ? "Macro UI update failed." : cause.getMessage();
            throw new IOException(msg, cause);
        }
    }

    private void sendMacroOutbound(String text) throws IOException, InterruptedException {
        if (!tncConnected) {
            throw new IOException("TNC not connected.");
        }
        ModemDriver asked = modem;
        if (asked == null) {
            throw new IOException("TNC not connected.");
        }
        Future<String> queued = arqTxExecutor.submit(() -> asked.sendText(text));
        try {
            debugLog.info("Macro outbound sent " + queued.get());
        } catch (InterruptedException e) {
            queued.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof InterruptedException ie) {
                throw ie;
            }
            String msg = cause == null || cause.getMessage() == null ? "Send failed." : cause.getMessage();
            throw new IOException(msg, cause);
        }
    }

    private void sendMacroCommand(String command) throws IOException, InterruptedException {
        ModemDriver asked = modem;
        if (!tncConnected || asked == null) {
            throw new IOException("TNC not connected.");
        }
        asked.macroCommand(command);
    }

    private void noticeWindowLater(ConnectionWindow window, String text) {
        runOnEdt(() -> noticeWindow(window, text));
    }

    /**
     * Listen FEC / End TX and CQ. The FEC buttons stay locked until the modem says the send is over. The text goes on
     * the transcript once the modem has taken it.
     *
     * @param failed run on the EDT if the modem doesn't take it
     * @return false when it can't be sent now, and {@code failed} won't be run
     */
    public boolean sendFec(ConnectionWindow window, String text, String action, Fec how, Runnable failed) {
        if (window == null || window.kind() != ConnectionWindow.Kind.LISTEN) {
            return false;
        }
        if (text == null || text.isBlank()) {
            noticeWindow(window, action + " — nothing to send.");
            return false;
        }
        ModemDriver asked = modem;
        if (!tncConnected || asked == null) {
            noticeWindow(window, action + " — TNC not connected.");
            return false;
        }
        if (!fecBusy.compareAndSet(false, true)) {
            noticeWindow(window, action + " — already in progress.");
            return false;
        }
        refreshFecControlLocks();
        mode = AppMode.UNPROTO;
        if (mainWindow != null) {
            mainWindow.refreshModeLabel();
        }

        Thread worker = new Thread(() -> {
            String[] detail = {""};
            boolean[] stillSending = {false};
            String failure = attempt(() -> detail[0] = asked.sendFec(text, how), stillSending);
            if (failure == null) {
                runOnEdt(() -> {
                    window.paintCannedLocalOutbound(text);
                    noticeWindow(window, action + " — sent " + detail[0] + " (grey until TX-empty).");
                    if (action.equals(CQ_ACTION)) {
                        onAir.cqSent();
                    }
                });
                return;
            }
            debugLog.info(action + " failed: " + failure);
            runOnEdt(() -> {
                // Otherwise Abort stays on, until the modem says that it is over.
                if (!stillSending[0]) {
                    fecFailed();
                }
                failed.run();
                noticeWindow(window, action + " — " + failure);
            });
        }, "send-fec");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    private void fecFailed() {
        fecOver();
        if (mode == AppMode.UNPROTO) {
            boolean listenOn = mainWindow != null && mainWindow.isListenSelected();
            mode = listenOn ? AppMode.LISTEN : AppMode.IDLE;
        }
        if (mainWindow != null) {
            mainWindow.refreshModeLabel();
        }
    }

    private void fecOver() {
        fecBusy.set(false);
        refreshFecControlLocks();
        onAir.passed();
    }

    /** Asked at connect, because the modem may keep it from last time. False when it can't be told. */
    private boolean readXmitInhibited(ModemDriver asked) {
        if (!hasFeature(Feature.XMIT_INHIBIT)) {
            return false;
        }
        boolean[] on = {false};
        String failure = attempt(() -> on[0] = asked.transmitInhibited());
        if (failure != null) {
            debugLog.info("XMIT inhibit not read: " + failure);
        }
        return on[0];
    }

    /** What an ARQ button does on the modem. Returns the notice to show. */
    @FunctionalInterface
    private interface ArqAction {
        String run(ModemDriver modem) throws IOException, InterruptedException;
    }

    /**
     * @param ordered    true for anything that sends text: it runs on {@link #arqTxExecutor} behind
     *                   earlier chat, so it can't overtake it
     * @param onDispatch run now, if there is a modem to ask; may be null
     * @param onFailure  run on the EDT; may be null
     */
    private void runArqAction(ConnectionWindow window, String name, boolean ordered, Runnable onDispatch,
                              Runnable onFailure, ArqAction action) {
        ModemDriver asked = modem;
        if (!tncConnected || asked == null) {
            noticeWindow(window, name + " — TNC not connected.");
            if (onFailure != null) {
                onFailure.run();
            }
            return;
        }
        if (onDispatch != null) {
            onDispatch.run();
        }
        Runnable body = () -> {
            String[] notice = {""};
            String failure = attempt(() -> notice[0] = action.run(asked));
            if (failure != null) {
                debugLog.info("ARQ " + name + " failed: " + failure);
            }
            runOnEdt(() -> {
                if (failure != null && onFailure != null) {
                    onFailure.run();
                }
                noticeWindow(window, failure == null ? notice[0] : name + " — " + failure);
            });
        };
        if (ordered) {
            arqTxExecutor.execute(body);
            return;
        }
        Thread worker = new Thread(body, "arq-" + name.replaceAll("\\s+", "-").toLowerCase());
        worker.setDaemon(true);
        worker.start();
    }

    /** {@code Name — sent A + B}, leaving out what is empty. */
    private static String sent(String name, String... parts) {
        return name + " — sent "
                + Stream.of(parts).filter(part -> !part.isEmpty()).collect(Collectors.joining(" + "));
    }

    /**
     * Send All on CHO: paint and clear Compose the same way Send does while ISS.
     * Empty when the setting is off or Compose is empty. Does not send.
     */
    private String takeSendAllCompose(ConnectionWindow window) throws IOException, InterruptedException {
        if (!config.isSendAllOnCho() || window == null) {
            return "";
        }
        AtomicReference<String> taken = new AtomicReference<>("");
        onEdt(() -> taken.set(window.takeComposeForHostSend()));
        String text = taken.get();
        return text == null ? "" : text;
    }

    /** Send All on CHO: Compose goes ahead of a changeover or disconnect. Returns its part of the notice. */
    private String sendComposeFirst(ModemDriver asked, ConnectionWindow window)
            throws IOException, InterruptedException {
        String compose = takeSendAllCompose(window);
        if (compose.isEmpty()) {
            return "";
        }
        asked.sendText(compose);
        return "Compose";
    }

    /** EDT drain of App TX. Empty when the buffer was blank. */
    private String drainAppTxOnEdt(ConnectionWindow window) throws IOException, InterruptedException {
        AtomicReference<String> pending = new AtomicReference<>("");
        onEdt(() -> pending.set(window.drainAppTxBufferToTranscript()));
        String text = pending.get();
        return text == null ? "" : text;
    }

    /** Grey transcript paint for canned HO / Disc text. No-op when there is no text. */
    private static void paintCannedIfPresent(ConnectionWindow window, String canned) {
        if (window != null) {
            window.paintCannedLocalOutbound(canned);
        }
    }

    private void noticeArq(ConnectionWindow window, String text) {
        noticeWindow(window, text);
    }

    private void noticeWindow(ConnectionWindow window, String text) {
        if (window != null) {
            window.showNotice(text);
        }
        debugLog.info((window != null ? window.kind() : "HOST") + ": " + text);
    }

    /**
     * What the connected modem reports, moved to the EDT in the order it came. Ignored once the modem
     * has been let go.
     */
    private final class ModemEvents implements ModemListener {

        private volatile boolean released;

        void release() {
            released = true;
        }

        private void onEdt(Runnable news) {
            if (!released) {
                runOnEdt(news);
            }
        }

        @Override
        public void textReceived(String text) {
            onEdt(() -> {
                ConnectionWindow target = inboundTranscriptTarget();
                if (target != null) {
                    target.appendRemoteText(text);
                } else {
                    debugLog.info("Text received with no active window, " + text.length() + " char(s)");
                }
            });
        }

        @Override
        public void connectFrameHeard(String call, String line) {
            onEdt(() -> {
                ConnectionWindow target = inboundTranscriptTarget();
                if (target == null || target != listenWindow) {
                    return;
                }
                noteConnectFrame(call);
                if (!config.isSuppressConnectFrames()) {
                    target.appendConnectFrame(line);
                }
            });
        }

        @Override
        public void linkUp(String peer, boolean longPath) {
            onEdt(() -> onLinkUp(peer + (longPath ? LONGPATH_TITLE_SUFFIX : "")));
        }

        @Override
        public void linkDown(String detail) {
            onEdt(() -> onLinkDown(detail));
        }

        @Override
        public void callFailed(String detail) {
            onEdt(() -> showCallNoAnswer(detail));
        }

        @Override
        public void fecEnded() {
            onEdt(AppController.this::fecOver);
        }

        @Override
        public void fecChanged() {
            onEdt(() -> {
                ModemDriver asked = modem;
                if (asked != null) {
                    fecAbility = asked.fec();
                    applyModemToChats();
                }
            });
        }

        @Override
        public void stateChanged(LinkState news) {
            onEdt(() -> showLinkState(news));
        }

        @Override
        public void connectionLost(String message) {
            onEdt(() -> onSerialFailure(message));
        }
    }

    /**
     * The connection to the modem failed (e.g. USB adapter unplugged). It is already closed;
     * treat it as a TNC disconnect. EDT.
     */
    private void onSerialFailure(String message) {
        if (modem == null) {
            return;
        }
        ModemDriver lost = releaseModem();
        String detail = message == null || message.isBlank() ? "no answer from it" : message;
        debugLog.info("TNC connection lost: " + detail);
        endLinkWindow("the connection to the TNC was lost.");
        stopCallingUi();
        setTncConnected(false);
        letGo("tnc-lost", false, lost);
        JOptionPane.showMessageDialog(mainWindow,
                "The connection to the TNC was lost: " + detail,
                "TNC connection lost",
                JOptionPane.ERROR_MESSAGE);
    }

    /** For a link that nobody hears of any more. Without this, the next station's text would come into its window. EDT. */
    private void endLinkWindow(String why) {
        ConnectionWindow arq = activeArqWindow;
        if (arq != null && arq.isSessionActive()) {
            markArqDead(arq);
            noticeArq(arq, "ARQ ended — " + why);
        }
    }

    /** Shows news from the modem on the window it concerns. EDT. */
    private void showLinkState(LinkState news) {
        if (news.activity() != null) {
            lastActivity = news.activity();
            ConnectionWindow target = activeLinkWindow();
            if (target != null) {
                target.showActivity(news.activity());
            }
        }
        ConnectionWindow arq = activeArqWindow;
        if (arq != null && arq.isSessionActive()) {
            arq.applyLinkState(news);
        } else if (news.mode() != null) {
            showMode(news.mode());
        }
    }

    /** The main window's Mode label when no ARQ window is live. EDT. */
    private void showMode(LinkState.Mode now) {
        switch (now) {
            case FEC -> mode = AppMode.UNPROTO;
            case LISTEN -> mode = AppMode.LISTEN;
            case STANDBY -> mode = AppMode.IDLE;
            default -> {
                return;
            }
        }
        if (mainWindow != null) {
            mainWindow.refreshModeLabel();
        }
    }

    /** ARQ active wins; else active Listen window. */
    private ConnectionWindow inboundTranscriptTarget() {
        if (activeArqWindow != null && activeArqWindow.isSessionActive()) {
            return activeArqWindow;
        }
        if (listenWindow != null && listenWindow.isSessionActive()) {
            return listenWindow;
        }
        return null;
    }

    /** Updates the connected flag and refreshes MainWindow (EDT-safe). */
    public void setTncConnected(boolean connected) {
        this.tncConnected = connected;
        if (!connected) {
            tncMycall = "";
            xmitInhibited = false;
            fecBusy.set(false);
            tellTools(ToolHost.Watcher::disconnected);
        }
        runOnEdt(() -> {
            if (mainWindow != null) {
                mainWindow.refreshConnectionState();
            }
            refreshFecControlLocks();
            onAir.changed();
            if (!connected) {
                // What the modem was doing is over. Without this, a window would go on showing it.
                lastActivity = null;
                ConnectionWindow showing = activeLinkWindow();
                if (showing != null) {
                    showing.showStandby();
                }
            }
        });
    }

    /**
     * TNC menu Connect: reach the selected modem, check it, and set it up. Runs off the EDT.
     * Begin ARQ calls a station ({@link #requestConnect}).
     */
    // ---- a modem nobody has tried yet

    /** Asked once in a run. @return false when the user would rather not */
    private boolean agreesToTry(ModemType type) throws InterruptedException {
        if (type.tested() || agreedToTry.contains(type.id())) {
            return true;
        }
        boolean agreed = modemPrompts.confirm("Untested modem",
                "The driver for the " + type.name() + " was written from its manual.", "",
                "Nobody has tried it on a real one yet, so some things may not work.\n"
                        + "Everything that is sent and received goes into a log in\n"
                        + modemFolder(type) + "\n"
                        + "Please send the log to " + AppConfig.SUPPORT_EMAIL + ", whether it works or not.\n"
                        + "Your callsign and chats are in it too.\n"
                        + "Connect now?");
        if (agreed) {
            agreedToTry.add(type.id());
        }
        return agreed;
    }

    private Path modemFolder(ModemType type) {
        return configStore.configDir().resolve("modems").resolve(type.folder());
    }

    /** For one connection. */
    private ModemDriver newDriver(ModemType type, OptionValues options) {
        ModemLog log = startModemLog(type, options);
        return log == null ? type.driver(driverContext) : log.watch(type.driver(watched(log)));
    }

    /** @return null for a modem that needs none */
    private ModemLog startModemLog(ModemType type, OptionValues options) {
        modemLogFile = null;
        if (type.tested()) {
            return null;
        }
        List<String> about = List.of(
                "PactorRATT's log of the modem " + type.name() + ". Nobody has tried its driver on a real one yet.",
                "Please send it to " + AppConfig.SUPPORT_EMAIL + ", whether it worked or not.",
                "It has everything that was sent and received, your callsign and chats included.",
                "Program: " + BuildInfo.displayBuild() + ", version " + BuildInfo.version().orElse("unknown") + ", built "
                        + BuildInfo.buildTime(),
                "Java " + System.getProperty("java.version") + " on " + System.getProperty("os.name") + " "
                        + System.getProperty("os.version") + ", " + System.getProperty("os.arch"),
                "Options: " + type.options().stream().map(option -> option.key() + "=" + options.get(option))
                        .collect(Collectors.joining(", ")));
        try {
            ModemLog log = ModemLog.start(modemFolder(type), about);
            Consumer<String> notes = log::note;
            debugLog.copyTo(notes);
            log.whenClosed(() -> debugLog.stopCopying(notes));
            modemLogFile = log.file();
            return log;
        } catch (IOException e) {
            debugLog.info("The modem log can't be written: " + e.getMessage());
            return null;
        }
    }

    private DriverContext watched(ModemLog log) {
        return new DriverContext(debugLog, driverContext.configDir(), driverContext.comPorts(),
                log.traffic(trafficToTools), driverContext.monitorNote());
    }

    /** Where the logs are, in the computer's own file manager. */
    public void openModemFolder() {
        Path folder = modemFolder(modemType());
        try {
            Files.createDirectories(folder);
            Desktop.getDesktop().open(folder.toFile());
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(mainWindow, "The folder is " + folder, "PactorRATT_Alpha",
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }

    // ---- the modem's own settings

    /** For the settings editor. Null when this kind of modem has none. */
    public ModemParameters modemParameters(ModemType type) {
        return type.parameters(configStore.configDir(), config.modemOptions(type.id()));
    }

    /** For whoever reads the log and wonders why the modem does something unexpected. */
    private void noteRiskySettings(ModemType type) {
        ModemParameters parameters = modemParameters(type);
        if (parameters == null) {
            return;
        }
        String changed = parameters.all().stream().filter(parameter -> parameter.access() == ModemParameter.Access.RISKY)
                .map(parameter -> changed(parameters, parameter)).filter(Objects::nonNull).collect(Collectors.joining(", "));
        if (!changed.isEmpty()) {
            debugLog.info("Risky modem settings the user has changed: " + changed);
        }
    }

    /** @return null when the user hasn't changed it. Of what isn't a number or out of a list, only the name: a text can be personal. */
    private static String changed(ModemParameters parameters, ModemParameter parameter) {
        String chosen = parameters.chosen(parameter);
        if (chosen == null || chosen.equals(parameters.usual(parameter))) {
            return null;
        }
        boolean harmless = !parameter.choices().isEmpty() || parameter.allowed().matches("-?\\d+ to -?\\d+");
        return parameter.key() + (harmless ? " " + chosen : "");
    }

    /**
     * The user has changed one in the editor. It counts from the next connect, and right away on a connected modem
     * that takes it now.
     *
     * @param value null for the modem's own
     * @param told  gets a sentence for the user, on the event thread
     */
    public void modemParameterChosen(ModemType type, ModemParameter parameter, String value, Consumer<String> told) {
        // Some are kept with the program's settings.
        saveConfig();
        ModemDriver connected = tncConnected && type.id().equals(config.getModem()) ? modem : null;
        if (connected == null) {
            told.accept("It counts from the next connect.");
            return;
        }
        Thread worker = new Thread(() -> {
            String result;
            try {
                OnAirSignal before = connected.onAir();
                result = connected.setParameter(parameter.key(), value) ? "The modem has it now."
                        : "It counts from the next connect.";
                if (!connected.onAir().equals(before)) {
                    runOnEdt(onAir::retuned);
                }
            } catch (IOException e) {
                result = "It counts from the next connect: " + e.getMessage();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            debugLog.info("Modem setting " + parameter.key() + " chosen. " + result);
            String say = result;
            runOnEdt(() -> told.accept(say));
        }, "modem-setting");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Goes to the modem only for its settings. Blocks, so not on the event thread. Close it when done: until then
     * the program can't connect.
     *
     * @return null when the user said no to a question
     * @throws IOException with a message for the user
     */
    public SettingsVisit visitModemSettings(ModemType type) throws IOException, InterruptedException {
        OptionValues options = config.modemOptions(type.id()).copy();
        String notReady = type.notReady(options);
        if (notReady != null) {
            throw new IOException(notReady);
        }
        if (tncConnected || !tncBusy.compareAndSet(false, true)) {
            throw new IOException("Disconnect first.");
        }
        SettingsVisit visit = null;
        ModemLog log = null;
        try {
            awaitLetGo();
            // It can still have the port, after a connect that failed.
            closeModem(takeRetained(), false);
            if (agreesToTry(type)) {
                log = startModemLog(type, options);
                visit = type.visitSettings(log == null ? driverContext : watched(log), options, modemPrompts);
                visit = visit == null || log == null ? visit : log.watch(visit);
            }
        } finally {
            if (visit == null) {
                tncBusy.set(false);
                if (log != null) {
                    log.close();
                }
            }
        }
        return visit == null ? null : new BusyVisit(visit);
    }

    /** Lets the program connect again once it is closed. */
    private final class BusyVisit implements SettingsVisit {

        private final SettingsVisit visit;

        private BusyVisit(SettingsVisit visit) {
            this.visit = visit;
        }

        @Override
        public String modem() {
            return visit.modem();
        }

        @Override
        public List<Difference> differences(SettingsBackup backup) {
            return visit.differences(backup);
        }

        @Override
        public List<Difference> restore(List<Difference> chosen) throws IOException, InterruptedException {
            return visit.restore(chosen);
        }

        @Override
        public void close() {
            try {
                visit.close();
            } finally {
                tncBusy.set(false);
            }
        }
    }

    public void connectTnc() {
        if (tncConnected) {
            JOptionPane.showMessageDialog(mainWindow,
                    "TNC is already connected.",
                    "PactorRATT_Alpha",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        ModemType type = modemType();
        OptionValues options = config.modemOptions(type.id()).copy();
        String notReady = type.notReady(options);
        if (notReady != null) {
            JOptionPane.showMessageDialog(mainWindow, notReady, "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!checkCallsigns(mainWindow)) {
            return;
        }
        if (!tncBusy.compareAndSet(false, true)) {
            return;
        }
        if (mainWindow != null) {
            mainWindow.refreshConnectionState();
        }
        Attempt started = new Attempt(type, options);
        synchronized (connection) {
            attempt = started;
            modemEvents = started.events;
        }
        started.setDaemon(true);
        started.start();
    }

    /** One connect, from the click until it has connected, failed or been cancelled. */
    private final class Attempt extends Thread {

        private final ModemType type;
        private final OptionValues options;
        private final ModemEvents events = new ModemEvents();
        /** Guarded by {@link #connection}. */
        private boolean cancelled;

        private Attempt(ModemType type, OptionValues options) {
            super("tnc-connect");
            this.type = type;
            this.options = options;
        }

        @Override
        public void run() {
            ModemDriver next = null;
            try {
                awaitLetGo();
                closeModem(takeRetained(), false);
                if (!agreesToTry(type)) {
                    finishConnect(this, null, OpenResult.cancelled());
                    return;
                }
                next = newDriver(type, options);
                OpenResult result = next.open(config.ownCalls(), options, modemPrompts, events);
                if (result.connected()) {
                    noteRiskySettings(type);
                }
                finishConnect(this, next, result);
            } catch (InterruptedException e) {
                closeModem(next, false);
                if (!isCancelled()) {
                    runOnEdt(() -> {
                        setTncConnected(false);
                        JOptionPane.showMessageDialog(mainWindow,
                                "TNC connection cancelled.",
                                "PactorRATT_Alpha",
                                JOptionPane.INFORMATION_MESSAGE);
                    });
                }
            } catch (RuntimeException e) {
                debugLog.info("The modem driver failed: " + e);
                closeModem(next, false);
                finishConnect(this, next, OpenResult.failed("The modem driver failed: " + e.getMessage()));
            } finally {
                synchronized (connection) {
                    // Otherwise it was cancelled, and the next one may be running.
                    if (attempt == this) {
                        attempt = null;
                        tncBusy.set(false);
                    }
                }
                runOnEdt(() -> {
                    if (mainWindow != null) {
                        mainWindow.refreshConnectionState();
                    }
                });
            }
        }

        private boolean isCancelled() {
            synchronized (connection) {
                return cancelled;
            }
        }
    }

    private void finishConnect(Attempt by, ModemDriver opened, OpenResult result) {
        boolean inhibited = result.connected() && readXmitInhibited(opened);
        // A window that shows traffic keeps the port open after a failed connect.
        boolean retain = !result.connected() && opened != null && opened.isOpen() && isAnyMonitorOpen();
        boolean kept;
        synchronized (connection) {
            kept = !by.cancelled && (result.connected() || retain);
            if (kept && result.connected()) {
                // Here and not on the EDT, so that a disconnect sees it.
                modem = opened;
                tncMycall = result.callsign();
                xmitInhibited = inhibited;
                fecAbility = opened.fec();
                missingFeatures = Set.copyOf(opened.missing());
            } else if (kept) {
                retainedModem = opened;
            }
        }
        if (!kept) {
            // Cancelling interrupted this thread, and giving the settings back must not be cut short.
            Thread.interrupted();
            closeModem(opened, false);
        } else if (retain) {
            debugLog.info("Keeping the connection open for a monitor window after connect failure");
        }
        if (by.isCancelled()) {
            return;
        }
        runOnEdt(() -> {
            if (by.isCancelled()) {
                // The disconnect has let the modem go.
                return;
            }
            switch (result.outcome()) {
                case CONNECTED -> {
                    setTncConnected(true);
                    applyModemToChats();
                    if (mainWindow != null && !missingFeatures.equals(shownMissing)) {
                        shownMissing = missingFeatures;
                        mainWindow.applyModem();
                    }
                    debugLog.info("TNC connected" + (result.model().isEmpty() ? "" : " (" + result.model() + ")"));
                    tellTools(ToolHost.Watcher::connected);
                    boolean fromStart = listenOnStartPending;
                    listenOnStartPending = false;
                    boolean checkbox = mainWindow != null && mainWindow.isListenSelected();
                    if ((fromStart || checkbox) && !hasActiveArq()) {
                        enterListenHostThenUi();
                    }
                }
                case REFUSED -> {
                    setTncConnected(false);
                    JOptionPane.showMessageDialog(mainWindow, result.message(), "Unsupported TNC",
                            JOptionPane.ERROR_MESSAGE);
                }
                case FAILED -> {
                    setTncConnected(false);
                    JOptionPane.showMessageDialog(mainWindow,
                            (result.message().isBlank() ? "TNC connection failed." : result.message())
                                    + (modemLogFile == null ? "" : "\n\nWhat was sent and received is in\n" + modemLogFile
                                    + "\nPlease send that file to " + AppConfig.SUPPORT_EMAIL + "."),
                            "TNC connection failed",
                            JOptionPane.ERROR_MESSAGE);
                }
                case CANCELLED -> {
                    setTncConnected(false);
                    debugLog.info("TNC connection cancelled by user");
                }
            }
        });
    }

    /**
     * Asks before the user does something that lets the modem go during a link.
     *
     * @param what ends the link, as the start of a sentence
     * @return true to go on
     */
    public boolean mayEndLink(Component over, String what) {
        if (!hasActiveArq()) {
            return true;
        }
        Object[] options = {"End the link", "Cancel"};
        return JOptionPane.showOptionDialog(over,
                "An ARQ link is active. " + what + " ends it at once, and drops text that hasn't been sent.",
                "PactorRATT_Alpha", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                options, options[1]) == 0;
    }

    /** TNC menu Disconnect: let the modem go and clear the connected flag. Ends a link's window too. */
    public void disconnectTnc() {
        disconnectTnc(false);
    }

    /**
     * @param programExit if true, block until the modem is closed.
     */
    private void disconnectTnc(boolean programExit) {
        Attempt cancelled;
        ModemDriver connected;
        synchronized (connection) {
            cancelled = attempt;
            attempt = null;
            if (cancelled != null) {
                cancelled.cancelled = true;
            }
            connected = releaseModem();
        }
        if (cancelled != null) {
            // It puts the modem's settings back by itself.
            lettingGo.add(cancelled);
            cancelled.interrupt();
        }
        if (!programExit) {
            runOnEdt(() -> endLinkWindow("the TNC was disconnected."));
        }
        // Before a new connect is allowed, so that it waits for this.
        letGo("tnc-disconnect", programExit, connected, takeRetained());
        setTncConnected(false);
        if (cancelled != null) {
            tncBusy.set(false);
        }
        stopCallingUi();
        if (mainWindow != null) {
            mainWindow.refreshConnectionState();
        }
        debugLog.info("TNC disconnect requested");
        if (programExit) {
            try {
                long end = System.nanoTime() + EXIT_WAIT_MS * 1_000_000;
                // Also one from before, when the user disconnected and then closed the program.
                for (Thread closing : lettingGo) {
                    closing.join(Math.max(1, (end - System.nanoTime()) / 1_000_000));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public AppMode mode() {
        return mode;
    }

    public void setMainWindow(MainWindow mainWindow) {
        this.mainWindow = mainWindow;
        if (mainWindow != null) {
            mainWindow.refreshMonitorLists();
        }
    }

    /** Listen inbound line completed, after backspaces. EDT. */
    public void onListenInboundLine(String line) {
        if (line == null || line.isEmpty()) {
            return;
        }
        CallsignLineParser.Hits hits = CallsignLineParser.parse(line);
        boolean changed = false;
        for (String call : hits.heard) {
            changed |= promoteMonitorCall(heardCalls, call);
        }
        for (String call : hits.mentioned) {
            changed |= promoteMonitorCall(mentionedCalls, call);
        }
        if (!changed) {
            return;
        }
        persistMonitorLists();
        if (mainWindow != null) {
            mainWindow.refreshMonitorLists();
        }
    }

    /**
     * Connect frame: never Heard/Mentioned. Session list updates only if a gate passes.
     */
    private void noteConnectFrame(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        connectFrameRecent.add(token);
        while (connectFrameRecent.size() > CallsignLineParser.CONNECT_WINDOW) {
            connectFrameRecent.remove(0);
        }
        String promo = CallsignLineParser.promoteConnect(connectFrameRecent);
        if (promo == null || !promoteMonitorCall(connectCalls, promo)) {
            return;
        }
        if (mainWindow != null) {
            mainWindow.refreshMonitorLists();
        }
    }

    private boolean promoteMonitorCall(List<String> list, String call) {
        if (call == null || call.isEmpty()) {
            return false;
        }
        String u = call.toUpperCase(Locale.ROOT);
        if (u.equals(bareCallsign())) {
            return false;
        }
        int existing = list.indexOf(u);
        if (existing == 0) {
            return false;
        }
        if (existing > 0) {
            list.remove(existing);
        }
        list.add(0, u);
        while (list.size() > ConfigStore.MONITOR_LIST_CAP) {
            list.remove(list.size() - 1);
        }
        return true;
    }

    private void persistMonitorLists() {
        try {
            configStore.saveMonitorList(configStore.heardFile(), heardCalls);
            configStore.saveMonitorList(configStore.mentionedFile(), mentionedCalls);
        } catch (IOException e) {
            debugLog.info("Could not save heard/mentioned: " + e.getMessage());
        }
    }

    public MainWindow mainWindow() {
        return mainWindow;
    }

    /** One-shot: open Listen after the next successful TNC connect, not before. */
    public void armListenOnStart() {
        listenOnStartPending = true;
    }

    /**
     * Forget saved main, ARQ, and FEC bounds, then stack whatever is open on the main window.
     */
    public void resetWindowLocations() {
        config.setWindowMain("");
        config.setWindowArq("");
        config.setWindowFec("");
        saveConfig();
        if (mainWindow == null) {
            return;
        }
        ArrayList<Window> stack = new ArrayList<>();
        if (listenWindow != null && listenWindow.isDisplayable()) {
            stack.add(listenWindow);
        }
        if (activeArqWindow != null && activeArqWindow.isDisplayable()) {
            stack.add(activeArqWindow);
        }
        for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
            if (w != null && w.isDisplayable() && w != activeArqWindow && w != listenWindow) {
                stack.add(w);
            }
        }
        WindowPlacement.restack(mainWindow, stack);
    }

    public boolean isFecSendInProgress() {
        return fecBusy.get();
    }

    /** EDT refresh of the FEC window buttons after {@link #fecBusy} or {@link #xmitInhibited} changes. */
    private void refreshFecControlLocks() {
        runOnEdt(() -> {
            if (listenWindow != null) {
                listenWindow.refreshControlLocks();
            }
        });
    }

    public void attachProgramSettings(ProgramSettingsDialog dialog) {
        programSettings = dialog;
    }

    public void detachProgramSettings(ProgramSettingsDialog dialog) {
        if (programSettings == dialog) {
            programSettings = null;
        }
    }

    /**
     * Write CQ text, footer, repeat, and how it goes out, and refresh Program settings if it is open.
     *
     * @param fecPicked a name out of {@link #fec}
     * @param own       the custom FEC for CQ
     */
    public void saveCqSettings(String canned, String footer, int repeat, String fecPicked, Fec own) {
        config.setCannedCqText(canned);
        config.setCannedCqFooter(footer);
        config.setCqRepeat(repeat);
        OptionValues options = config.modemOptions(config.getModem());
        options.set(FecSettings.CQ_MODE, fecPicked);
        if (!fec().custom().isEmpty()) {
            options.set(FecSettings.CQ_CUSTOM, own.saved());
        }
        saveConfig();
        refreshFecControlLocks();
        if (programSettings != null && programSettings.isDisplayable()) {
            programSettings.showSavedCq(
                    config.getCannedCqText(), config.getCannedCqFooter(), config.getCqRepeat());
        }
    }

    /**
     * FEC/Monitor click while the window exists. Stays checked. Minimizes or restores.
     * The modem isn't told.
     */
    private void toggleListenWindow() {
        if (mainWindow != null) {
            mainWindow.setListenToggleSilently(true);
        }
        if (listenWindow == null) {
            return;
        }
        if (listenWindow.isMinimized()) {
            listenWindow.restoreAt(null);
        } else {
            listenWindow.minimizeToTaskbar();
        }
    }

    public void saveConfig() {
        try {
            configStore.save(config);
            debugLog.setEnabled(config.isDebugLogEnabled());
            debugLog.info("Config saved");
        } catch (IOException e) {
            JOptionPane.showMessageDialog(mainWindow,
                    "Could not save settings:\n" + e.getMessage(),
                    "PactorRATT_Alpha",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Dial frequency, or null when none was ever entered. Never depends on the TNC. */
    public Frequency frequency() {
        return config.getFrequency();
    }

    /**
     * The operator set the frequency: Enter, a favorite, or the wheel. EDT. Nothing is sent to a radio
     * yet. CAT control belongs here for sending; a change reported by the radio must not come through
     * here, or it would be sent straight back.
     */
    public void setFrequency(Frequency frequency) {
        if (frequency == null || frequency.equals(config.getFrequency())) {
            return;
        }
        config.setFrequency(frequency);
        frequencySaveTimer.restart();
        if (mainWindow != null) {
            mainWindow.refreshFrequency();
        }
        onAir.retuned();
    }

    // ---- on-air reports

    /** What there is to report now, or null while reports are off or the station isn't on the air. EDT. */
    private OnAirReport onAirReport() {
        ModemDriver connected = modem;
        if (!config.isOnAirReports() || !tncConnected || connected == null) {
            noReportsWhy = "";
            return null;
        }
        String locator = GridSquare.tidy(config.getGridSquare());
        String why = !OnAirReport.isCallsign(bareCallsign()) ? "the callsign in the settings can't be used"
                : locator == null ? "the grid square in the settings is empty or wrong"
                : frequency() == null ? "no frequency is set" : "";
        if (!why.equals(noReportsWhy)) {
            noReportsWhy = why;
            if (!why.isEmpty()) {
                debugLog.info("No on-air reports: " + why);
            }
        }
        if (!why.isEmpty()) {
            return null;
        }
        OnAirSignal signal = connected.onAir();
        return new OnAirReport(bareCallsign(), config.getStationId(),
                OnAirReport.centerKhz(frequency(), signal.centerHz()), onAirActivity(), onAirStatus(), locator,
                signal.highestLevel(), modemType().folder(), "PactorRATT_Alpha " + BuildInfo.displayBuild(), simulated);
    }

    private String onAirActivity() {
        String call = callingCallsign;
        if (hasActiveArq()) {
            return OnAirReport.linkedWith(linkedCall);
        }
        if (calling && call != null) {
            return OnAirReport.calling(call.replace("!", ""));
        }
        if (isFecSendInProgress()) {
            return OnAirReport.FEC;
        }
        return mainWindow != null && mainWindow.isListenSelected() ? OnAirReport.LISTENING : OnAirReport.IDLE;
    }

    /**
     * Gives this copy its station ID, once, when reports are on. The caller saves the settings.
     *
     * @return true when there is a new one
     */
    public boolean prepareStationId() {
        if (!config.isOnAirReports() || OnAirReport.isStationId(config.getStationId())) {
            return false;
        }
        config.setStationId(OnAirReport.newStationId());
        return true;
    }

    /** The settings that on-air reports go by may have changed. EDT. */
    public void onAirSettingsSaved() {
        if (config.isOnAirReports()) {
            onAir.changed();
        } else {
            onAir.quit();
        }
        if (mainWindow != null) {
            mainWindow.refreshOnAirStatus();
        }
    }

    /** What the user says about the station in on-air reports. May be empty. */
    public String onAirStatus() {
        return StatusText.tidy(config.getOnAirStatus());
    }

    /** The user has accepted a new text. EDT. */
    public void setOnAirStatus(String text) {
        String tidy = StatusText.tidy(text);
        if (tidy.equals(onAirStatus())) {
            return;
        }
        config.setOnAirStatus(tidy);
        saveQuietly("the on-air status");
        onAir.changed();
    }

    /** Saves without a dialog: the wheel would raise one after every turn. Exit saves again and reports. */
    private void saveFrequencyQuietly() {
        saveQuietly("the frequency");
    }

    private void saveQuietly(String what) {
        try {
            configStore.save(config);
        } catch (IOException e) {
            debugLog.info("Could not save " + what + ": " + e.getMessage());
        }
    }

    /** Redraws the buddies after the name width changes in Program settings. */
    public void refreshBuddies() {
        if (mainWindow != null) {
            mainWindow.refreshBuddies();
        }
    }

    /** Redraws the frequency after its unit changes in Program settings. */
    public void refreshFrequencyUnit() {
        if (mainWindow != null) {
            mainWindow.refreshFrequency();
        }
    }

    public List<SavedFrequency> savedFrequencies() throws IOException {
        return configStore.loadFrequencies();
    }

    /**
     * Adds a favorite, or renames the one already saved for that frequency.
     * @return a warning to show, or null when saved
     */
    public String saveFavoriteFrequency(Frequency frequency, String name) {
        String nameError = Buddy.nameError(name);
        if (nameError != null) {
            return nameError;
        }
        try {
            configStore.addFrequency(new SavedFrequency(frequency, name));
            return null;
        } catch (IOException e) {
            debugLog.info("Could not save favorite frequency: " + e.getMessage());
            return "Could not save the favorite.";
        }
    }

    /** @return a warning to show, or null when removed */
    public String removeFavoriteFrequency(Frequency frequency) {
        try {
            configStore.removeFrequency(frequency);
            return null;
        } catch (IOException e) {
            debugLog.info("Could not remove favorite frequency: " + e.getMessage());
            return "Could not remove the favorite.";
        }
    }

    public void setListenEnabled(boolean enabled) {
        if (listenWindow != null && listenWindow.isDisplayable()) {
            toggleListenWindow();
            return;
        }
        if (enabled) {
            if (mode == AppMode.ARQ || hasActiveArq()) {
                // The Listen window may exist but inactive while ARQ is active.
                ensureListenWindow(false);
                if (mainWindow != null) {
                    mainWindow.setListenToggleSilently(true);
                }
                tellListen(true, false);
                return;
            }
            enterListenHostThenUi();
        } else {
            ConnectionWindow closing = listenWindow;
            listenWindow = null;
            if (closing != null) {
                closing.dispose();
            }
            if (mode == AppMode.LISTEN || mode == AppMode.UNPROTO) {
                mode = AppMode.IDLE;
            }
            if (mainWindow != null) {
                mainWindow.refreshModeLabel();
            }
            tellListen(false, false);
        }
    }

    /** Listen ON: shows it at once, and takes it back if the modem can't. */
    private void enterListenHostThenUi() {
        applyListenUiOn();
        tellListen(true, true);
    }

    /**
     * Keeps the modem's Listen the same as the FEC/Monitor button. The driver sees to when that is
     * possible, so this is told of every change, during a link too.
     *
     * @param asked true when the user turned it on, and should hear why it couldn't be
     */
    private void tellListen(boolean on, boolean asked) {
        onAir.changed();
        ModemDriver told = modem;
        if (told == null || !hasFeature(Feature.LISTEN)) {
            return;
        }
        listenExecutor.execute(() -> {
            String failure = attempt(() -> told.setListen(on));
            if (failure == null) {
                return;
            }
            debugLog.info("Listen " + (on ? "on" : "off") + " failed: " + failure);
            if (on && asked) {
                runOnEdt(() -> refuseListenOn("Listen was not turned on.\n" + failure));
            }
        });
    }

    private void applyListenUiOn() {
        if (mode == AppMode.ARQ || hasActiveArq()) {
            ensureListenWindow(false);
            if (mainWindow != null) {
                mainWindow.setListenToggleSilently(true);
                mainWindow.refreshModeLabel();
            }
            return;
        }
        mode = AppMode.LISTEN;
        ensureListenWindow(true);
        if (mainWindow != null) {
            mainWindow.setListenToggleSilently(true);
            mainWindow.refreshModeLabel();
        }
    }

    private void refuseListenOn(String message) {
        ConnectionWindow closing = listenWindow;
        listenWindow = null;
        if (closing != null) {
            closing.dispose();
        }
        if (mode == AppMode.LISTEN || mode == AppMode.UNPROTO) {
            mode = AppMode.IDLE;
        }
        if (mainWindow != null) {
            mainWindow.setListenToggleSilently(false);
            mainWindow.refreshModeLabel();
        }
        onAir.changed();
        JOptionPane.showMessageDialog(mainWindow, message, "PactorRATT_Alpha",
                JOptionPane.WARNING_MESSAGE);
    }

    /**
     * Asks the modem once when a connection window is created. Paints the chip only if that window
     * is still the active link window when the answer arrives. Later answers do not move the chip.
     */
    private void seedLinkStatus(ConnectionWindow window) {
        if (window == null || !tncConnected || modem == null) {
            return;
        }
        LinkState.Activity atStart = lastActivity;
        Thread worker = new Thread(() -> {
            try {
                LinkState.Activity activity = readLinkState().activity();
                if (activity == null) {
                    return;
                }
                runOnEdt(() -> {
                    if (lastActivity != atStart || window != activeLinkWindow()) {
                        return;
                    }
                    lastActivity = activity;
                    window.showActivity(activity);
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                debugLog.info("Link-status seed interrupted");
            } catch (IOException e) {
                debugLog.info("Link-status seed failed: " + e.getMessage());
            }
        }, "link-status-seed");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyRememberedLinkStatus(ConnectionWindow window) {
        if (window == null) {
            return;
        }
        if (lastActivity != null) {
            window.showActivity(lastActivity);
        } else {
            window.showStandby();
        }
    }

    /**
     * Live ARQ window, otherwise the session-active Listen window.
     */
    private ConnectionWindow activeLinkWindow() {
        if (activeArqWindow != null && activeArqWindow.isSessionActive()
                && !activeArqWindow.isLinkStatusFrozen()) {
            return activeArqWindow;
        }
        if (listenWindow != null && listenWindow.isSessionActive()
                && !listenWindow.isLinkStatusFrozen()) {
            return listenWindow;
        }
        return null;
    }

    private void ensureListenWindow(boolean active) {
        boolean created = listenWindow == null;
        if (created) {
            listenWindow = new ConnectionWindow(this, ConnectionWindow.Kind.LISTEN, "Listen");
            listenWindow.setInboundLineListener(this::onListenInboundLine);
            listenWindow.setVisible(true);
        }
        boolean live = active && mode != AppMode.ARQ;
        listenWindow.setSessionActive(live);
        if (!live) {
            listenWindow.showInactive();
        } else {
            applyRememberedLinkStatus(listenWindow);
            if (created) {
                seedLinkStatus(listenWindow);
            }
        }
        if (!tncConnected) {
            listenWindow.showNotice("Offline preview — TNC not connected. Layout only.");
        }
    }

    /**
     * Begin ARQ, or a double-click in the station tree: call a station. The ARQ window opens once there
     * is a link, the same as for an incoming call. The long path box, or a {@code !} before the
     * callsign, asks for the long path.
     * Does not rewrite the callsign field.
     */
    public void requestConnect(String remoteCallsign) {
        if (!tncConnected) {
            JOptionPane.showMessageDialog(mainWindow,
                    "TNC is not connected. Use TNC → Connect.",
                    "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (xmitInhibited) {
            // Begin ARQ is disabled; a double-click in the station tree still gets here.
            JOptionPane.showMessageDialog(mainWindow,
                    "XMIT Inhibit is on. Turn it off under TNC → XMIT Inhibit before calling.",
                    "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (hasActiveArq()) {
            JOptionPane.showMessageDialog(mainWindow,
                    "An ARQ link is already active.",
                    "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        String typed = remoteCallsign == null ? "" : remoteCallsign.trim().toUpperCase(Locale.ROOT);
        // A leading ! is this program's short way to ask for long path.
        boolean longPath = typed.startsWith("!") || mainWindow != null && mainWindow.isLongpathSelected();
        String call = typed.startsWith("!") ? typed.substring(1).trim() : typed;
        if (call.isEmpty()) {
            JOptionPane.showMessageDialog(mainWindow,
                    "Enter a remote callsign.",
                    "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (longPath && !hasFeature(Feature.LONG_PATH)) {
            JOptionPane.showMessageDialog(mainWindow,
                    "This modem can't call over the long path. Leave out the !.",
                    "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        ModemDriver asked = modem;
        if (asked == null) {
            return;
        }

        int epoch = beginCalling((longPath ? "!" : "") + call,
                modemType().noAnswerSeconds() + modemType().signOffSeconds());
        if (listenWindow != null && listenWindow.isDisplayable()) {
            listenWindow.uncheckAway();
        }
        Thread worker = new Thread(() -> {
            boolean[] stillSending = {false};
            String failure = attempt(() -> asked.call(call, longPath), stillSending);
            if (failure != null) {
                debugLog.info("Call to " + call + " failed: " + failure);
                runOnEdt(() -> {
                    if (stillSending[0]) {
                        tellStillCalling(epoch, failure);
                    } else {
                        failCallingIfCurrent(epoch, "Connect failed: " + failure);
                    }
                });
            }
        }, "arq-call");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Cancel an outbound call (main-window Cancel, or Abort in the Calling window). Both stay until the modem has
     * stopped calling.
     */
    public void cancelOutboundCall() {
        if (!calling || cancelling) {
            return;
        }
        ModemDriver asked = modem;
        if (asked == null) {
            stopCallingUi();
            return;
        }
        int epoch = callingEpoch.get();
        cancelling = true;
        // Only the modem can say that this call is over now.
        callingTimer.stop();
        if (mainWindow != null) {
            mainWindow.setCallStopping(true);
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> debugLog.info("Call cancel — sent " + asked.cancelCall()));
            if (failure != null) {
                debugLog.info("Call cancel failed: " + failure);
            }
            runOnEdt(() -> callCancelled(epoch, failure));
        }, "arq-call-cancel");
        worker.setDaemon(true);
        worker.start();
    }

    /** @param failure null when the modem has stopped */
    private void callCancelled(int epoch, String failure) {
        if (callingEpoch.get() != epoch) {
            // It was answered, gave up by itself, or the modem was let go.
            return;
        }
        if (failure == null) {
            stopCallingUi();
            return;
        }
        cancelling = false;
        callingTimer.restart();
        if (mainWindow != null) {
            mainWindow.setCallStopping(false);
        }
        refreshModemState();
        showConnectError("The call wasn't cancelled, so the radio may still be transmitting.\n" + failure
                + "\nPress Cancel to try again.");
    }

    // ---- what is on the air without a link, for an exit

    /** What the modem is sending without a link, as a sentence, or null. */
    public String sendingWithoutLink() {
        String call = callingCallsign;
        return calling && call != null ? "A call to " + call.replace("!", "") + " is going out."
                : isFecSendInProgress() ? "FEC is being sent." : null;
    }

    /**
     * Stops a call or an FEC send.
     *
     * @param told gets null once the modem has stopped, or why it isn't known to have. On the EDT
     */
    public void stopSending(Consumer<String> told) {
        ModemDriver asked = modem;
        if (asked == null) {
            runOnEdt(() -> told.accept(null));
            return;
        }
        boolean call = calling;
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> {
                if (call) {
                    asked.cancelCall();
                } else if (!asked.abort(ModemDriver.AbortWhat.FEC, NO_PROGRESS)) {
                    throw new IOException("FEC is still on.");
                }
            });
            debugLog.info("Stop before exit: " + (failure == null ? "done" : failure));
            runOnEdt(() -> told.accept(failure));
        }, "stop-sending");
        worker.setDaemon(true);
        worker.start();
    }

    private static final ModemDriver.AbortProgress NO_PROGRESS = new ModemDriver.AbortProgress() {
        @Override
        public void attempted() {
        }

        @Override
        public void retrying() {
        }
    };

    /** Inbound or outbound; one ARQ window-open path. */
    private void onLinkUp(String peerTitle) {
        stopCallingUi();
        if (hasActiveArq()) {
            debugLog.info("Link up ignored — ARQ already active: " + peerTitle);
            return;
        }
        if (config.isOnlyOneArqWindow()) {
            closeLeftoverArqWindows();
        }
        linkedCall = peerTitle.replace(LONGPATH_TITLE_SUFFIX, "").strip();
        openArqWindowForLink(peerTitle);
        onAir.linkStarted();
        refreshModemState();
    }

    /** Marks the ARQ window dead. {@code detail} is the modem's own account of why. */
    private void onLinkDown(String detail) {
        if (calling) {
            stopCallingUi();
        }
        if (!hasActiveArq()) {
            debugLog.info("Link down ignored — no active ARQ: " + detail);
            refreshModemState();
            return;
        }
        ConnectionWindow arq = activeArqWindow;
        String notice = "ARQ ended — " + detail + ".";
        markArqDead(arq);
        noticeArq(arq, notice);
        debugLog.info(notice);
    }

    /** @param noAnswerSeconds how long to wait before saying so, in case the modem doesn't */
    private int beginCalling(String call, int noAnswerSeconds) {
        int epoch = callingEpoch.incrementAndGet();
        calling = true;
        cancelling = false;
        callingCallsign = call;
        if (mainWindow != null) {
            mainWindow.setCallingDisplay(call);
        }
        if (callingTimer == null) {
            callingTimer = new Timer(0, e -> showCallNoAnswer("No answer in time"));
            callingTimer.setRepeats(false);
        }
        callingTimer.setInitialDelay(noAnswerSeconds * 1000);
        callingTimer.restart();
        debugLog.info("Calling " + call);
        return epoch;
    }

    private void stopCallingUi() {
        stopCallingState();
        if (mainWindow != null) {
            mainWindow.setCallingDisplay(null);
        }
    }

    private void stopCallingState() {
        callingEpoch.incrementAndGet();
        calling = false;
        cancelling = false;
        callingCallsign = null;
        if (callingTimer != null) {
            callingTimer.stop();
        }
        onAir.passed();
    }

    /**
     * {@code <call> no answer} on the Calling strip; hide Cancel. Does not Abort.
     * Used when the modem says so, and after its usual time in case it doesn't.
     */
    private void showCallNoAnswer(String reason) {
        if (!calling) {
            debugLog.info(reason + " ignored — not calling");
            return;
        }
        String call = callingCallsign;
        stopCallingState();
        if (mainWindow != null) {
            mainWindow.setCallNoAnswerDisplay(call);
        }
        debugLog.info(reason + " — " + call + " no answer");
        refreshModemState();
    }

    /** The Calling window stays, so the call can be cancelled. */
    private void tellStillCalling(int epoch, String failure) {
        // A Cancel that is on its way tells how it went itself.
        if (callingEpoch.get() == epoch && !cancelling) {
            showConnectError("Connect failed, and the radio may still be transmitting.\n" + failure
                    + "\nPress Cancel to stop it.");
        }
    }

    private void failCallingIfCurrent(int epoch, String message) {
        if (callingEpoch.get() != epoch) {
            return;
        }
        stopCallingUi();
        showConnectError(message);
        refreshModemState();
    }

    /** Asks the modem for its state after a call, for the Mode label. The answer comes as an event. */
    private void refreshModemState() {
        if (modem == null) {
            return;
        }
        Thread worker = new Thread(() -> {
            try {
                readLinkState();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                debugLog.info("Post-call state check interrupted");
            } catch (IOException e) {
                debugLog.info("Post-call state check failed: " + e.getMessage());
            }
        }, "arq-call-state");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Dispose ARQ windows left from an earlier link. A still-active session is not
     * passed here. No Abort dialog, and nothing is aborted. {@code dispose()} does not
     * run {@link #onConnectionWindowClosed}, so Listen is not restored.
     */
    private void closeLeftoverArqWindows() {
        boolean remembered = false;
        if (activeArqWindow != null && !activeArqWindow.isSessionActive()) {
            remembered = quietDisposeWindow(activeArqWindow);
            activeArqWindow = null;
        }
        for (ConnectionWindow window : new ArrayList<>(deadArqWindows)) {
            if (window != null && window.kind() == ConnectionWindow.Kind.ARQ) {
                remembered |= quietDisposeWindow(window);
            }
        }
        if (remembered) {
            saveConfig();
        }
    }

    /** Remember bounds, drop the list reference, dispose. Returns true if bounds were stored. */
    private boolean quietDisposeWindow(ConnectionWindow window) {
        if (window == null) {
            return false;
        }
        boolean remembered = false;
        if (window.isDisplayable()) {
            window.rememberBounds();
            remembered = true;
        }
        deadArqWindows.remove(window);
        window.dispose();
        return remembered;
    }

    /** Opens the ARQ window for a new link, inbound or outbound. */
    private void openArqWindowForLink(String call) {
        if (activeArqWindow != null) {
            return;
        }
        mode = AppMode.ARQ;
        Rectangle fecBounds = null;
        boolean away = false;
        boolean restoreFec = false;
        boolean reopenListen = false;
        if (listenWindow != null && listenWindow.isDisplayable()) {
            fecBounds = listenWindow.placementBounds();
            away = listenWindow.isAwayChecked();
            if (config.isCloseFecOnArqLink()) {
                reopenListen = config.isListenOnStart();
                closeFecWindowForArqLink();
            } else {
                listenWindow.setSessionActive(false);
                listenWindow.showInactive();
                listenWindow.minimizeToTaskbar();
                if (mainWindow != null) {
                    mainWindow.setListenToggleSilently(true);
                }
                restoreFec = true;
            }
        }
        for (ConnectionWindow dead : deadArqWindows) {
            if (dead != null) {
                dead.setRestoreFecOnClose(false);
                dead.setReopenListenOnClose(false);
            }
        }
        activeArqWindow = new ConnectionWindow(this, ConnectionWindow.Kind.ARQ, call);
        activeArqWindow.setRestoreFecOnClose(restoreFec);
        activeArqWindow.setReopenListenOnClose(reopenListen);
        if (fecBounds != null) {
            activeArqWindow.setBounds(fecBounds.x, fecBounds.y, fecBounds.width, fecBounds.height);
        }
        if (away) {
            activeArqWindow.preloadAwayText(config.getAwayMsg());
        }
        activeArqWindow.setSessionActive(true);
        activeArqWindow.setVisible(true);
        seedLinkStatus(activeArqWindow);
        refreshFecControlLocks();
        if (mainWindow != null) {
            mainWindow.hideCallingDialog();
            mainWindow.refreshModeLabel();
            SwingUtilities.invokeLater(mainWindow::hideCallingDialog);
        }
        debugLog.info("ARQ window opened for " + call);
    }

    /**
     * Close the FEC window and uncheck Listen. The modem stays on the new ARQ link.
     */
    private void closeFecWindowForArqLink() {
        ConnectionWindow closing = listenWindow;
        listenWindow = null;
        if (mainWindow != null) {
            mainWindow.setListenToggleSilently(false);
        }
        tellListen(false, false);
        if (closing != null && closing.isDisplayable()) {
            closing.rememberBounds();
            saveConfig();
        }
        if (closing != null) {
            closing.dispose();
        }
    }

    private void showConnectError(String message) {
        JOptionPane.showMessageDialog(mainWindow,
                message,
                "PactorRATT_Alpha",
                JOptionPane.ERROR_MESSAGE);
    }

    /** Offline UI helper: open a dead/preview ARQ window for layout testing. */
    public void openPreviewArqWindow() {
        ConnectionWindow preview = new ConnectionWindow(this, ConnectionWindow.Kind.ARQ, "PREVIEW");
        preview.setSessionActive(false);
        preview.startArqTxPreview();
        preview.showNotice("Offline preview window — not linked.");
        preview.setVisible(true);
        deadArqWindows.add(preview);
    }

    /** Offline UI helper: open a Listen/FEC window for layout testing. Nothing goes to the modem. */
    public void openPreviewFecWindow() {
        ConnectionWindow preview = new ConnectionWindow(this, ConnectionWindow.Kind.LISTEN, "PREVIEW");
        preview.setSessionActive(false);
        preview.showNotice("Offline preview — TNC not connected. Layout only.");
        preview.setVisible(true);
        deadArqWindows.add(preview);
    }

    public void onConnectionWindowClosed(ConnectionWindow window) {
        if (window == listenWindow) {
            listenWindow = null;
            if (mode == AppMode.LISTEN || mode == AppMode.UNPROTO) {
                mode = AppMode.IDLE;
            }
            if (mainWindow != null) {
                mainWindow.setListenToggleSilently(false);
                mainWindow.refreshModeLabel();
            }
            tellListen(false, false);
            return;
        }
        boolean tracked = window == activeArqWindow;
        if (tracked) {
            activeArqWindow = null;
            onAir.changed();
        }
        deadArqWindows.remove(window);
        if (tracked || window.restoresFecOnClose() || window.reopensListenOnClose()) {
            finishArqClose(window);
        }
    }

    /**
     * After an ARQ window is disposed: put a minimized FEC window back on the ARQ
     * window's final bounds, or open a new one when Close FEC on ARQ link had
     * disposed it and Listen on start is set. A FEC window the user had already
     * closed is left closed.
     */
    private void finishArqClose(ConnectionWindow window) {
        if (window.restoresFecOnClose() && listenWindow != null && listenWindow.isDisplayable()) {
            listenWindow.restoreAt(window.placementBounds());
            resumeListenUi();
        } else if (window.reopensListenOnClose() && config.isListenOnStart()) {
            resumeListenUi();
        } else if (mainWindow != null && mainWindow.isListenSelected()) {
            mode = AppMode.LISTEN;
            ensureListenWindow(true);
        } else {
            mode = AppMode.IDLE;
        }
        if (mainWindow != null) {
            mainWindow.refreshModeLabel();
        }
        refreshFecControlLocks();
    }

    /** FEC window is on screen again and the FEC/Monitor button stays checked. */
    private void resumeListenUi() {
        if (mainWindow != null) {
            mainWindow.setListenToggleSilently(true);
        }
        tellListen(true, false);
        mode = AppMode.LISTEN;
        ensureListenWindow(true);
    }

    public boolean hasActiveArq() {
        return activeArqWindow != null && activeArqWindow.isSessionActive();
    }

    public ConnectionWindow activeArqWindow() {
        return activeArqWindow;
    }

    public void markArqDead(ConnectionWindow window) {
        if (window == activeArqWindow) {
            window.showDead();
            activeArqWindow = null;
            deadArqWindows.add(window);
            window.setSessionActive(false);
            if (mainWindow != null && mainWindow.isListenSelected()) {
                mode = AppMode.LISTEN;
                ensureListenWindow(true);
            } else {
                mode = AppMode.IDLE;
            }
            if (mainWindow != null) {
                mainWindow.refreshModeLabel();
            }
            onAir.changed();
        }
    }

    public void shutdown() {
        frequencySaveTimer.stop();
        rememberOpenConnectionBounds();
        // It goes out while the modem is being let go.
        long lastReportBy = System.nanoTime() + LAST_REPORT_WAIT_MS * 1_000_000;
        onAir.close();
        disconnectTnc(true);
        reportSender.close(Math.max(1, (lastReportBy - System.nanoTime()) / 1_000_000));
        arqTxExecutor.shutdownNow();
        if (debugMonitorWindow != null) {
            debugMonitorWindow.dispose();
        }
        toolWindows.values().forEach(Window::dispose);
        saveConfig();
        debugLog.close();
        if (listenWindow != null) {
            listenWindow.dispose();
        }
        if (activeArqWindow != null) {
            activeArqWindow.dispose();
        }
        for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
            w.dispose();
        }
        deadArqWindows.clear();
    }

    /** Live FEC and ARQ win over preview windows that share the same saved slot. */
    private void rememberOpenConnectionBounds() {
        for (ConnectionWindow w : new ArrayList<>(deadArqWindows)) {
            if (w != null && w.isDisplayable()) {
                w.rememberBounds();
            }
        }
        if (activeArqWindow != null && activeArqWindow.isDisplayable()) {
            activeArqWindow.rememberBounds();
        }
        if (listenWindow != null && listenWindow.isDisplayable()) {
            listenWindow.rememberBounds();
        }
    }

    public void runOnEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }
}
