package com.pactorratt.alpha.app;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.HostCommandIni;
import com.pactorratt.alpha.config.MacroFile;
import com.pactorratt.alpha.config.SavedFrequency;
import com.pactorratt.alpha.hostmode.DigitalLedState;
import com.pactorratt.alpha.hostmode.HostSession;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemListener;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OpenResult;
import com.pactorratt.alpha.modem.pk232.Pk232ModemDriver;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.ui.ConnectionWindow;
import com.pactorratt.alpha.ui.DebugMonitorWindow;
import com.pactorratt.alpha.ui.DebugSettingsDialog;
import com.pactorratt.alpha.ui.DisplayMonitorWindow;
import com.pactorratt.alpha.ui.MainWindow;
import com.pactorratt.alpha.ui.ModemPromptDialogs;
import com.pactorratt.alpha.ui.PdBugCheckWindow;
import com.pactorratt.alpha.ui.ProgramSettingsDialog;
import com.pactorratt.alpha.ui.StatusMonitorWindow;
import com.pactorratt.alpha.ui.Ubit10MonitorWindow;
import com.pactorratt.alpha.ui.WindowPlacement;
import com.pactorratt.alpha.util.DebugLog;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.function.Supplier;

/**
 * Coordinates modes, windows, and TNC Host session lifecycle.
 */
public final class AppController {

    private static final long ARQ_HOST_TIMEOUT_MS = 2000;
    /** Default RECeive character (CTRL-D) — disconnect / FEC end after TNC TX clears. */
    private static final byte RECEIVE_CHAR_CTRL_D = 0x04;
    /** Host PTSend used only by the PD bug check (100 baud, 3 repeats). */
    private static final String PD_BUG_COMMAND = "PD1,3";
    private static final int PD_BUG_PAYLOAD_LEN = 32;
    /** Inclusive Traffic-to-Idle dwell that means the repeat count was ignored. */
    private static final long PD_BUG_BUG_MIN_MS = 3_500;
    private static final long PD_BUG_BUG_MAX_MS = 4_500;
    /** Inclusive dwell for three 100-baud passes of 32 bytes. */
    private static final long PD_BUG_OK_MIN_MS = 11_000;
    private static final long PD_BUG_OK_MAX_MS = 13_000;
    private static final String LONGPATH_TITLE_SUFFIX = " via LONGPATH";

    private final Path portableRoot;
    private final ConfigStore configStore;
    private final AppConfig config;
    private final DebugLog debugLog;
    private final ModemDrivers modemDrivers;
    private final DriverContext driverContext;
    private final ModemPrompts modemPrompts;
    private final CopyOnWriteArrayList<SerialByteListener> serialTaps = new CopyOnWriteArrayList<>();
    private final SerialByteListener serialTapFanout = (tx, data, off, len) -> {
        for (SerialByteListener listener : serialTaps) {
            try {
                listener.onSerialBytes(tx, data, off, len);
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
    private StatusMonitorWindow statusMonitorWindow;
    private Ubit10MonitorWindow ubit10MonitorWindow;
    private PdBugCheckWindow pdBugCheckWindow;
    private DisplayMonitorWindow displayMonitorWindow;
    private final List<ConnectionWindow> deadArqWindows = new ArrayList<>();

    /** The connected modem, or null. */
    private volatile ModemDriver modem;
    /** What hears {@link #modem}. */
    private volatile ModemEvents modemEvents;
    /** The PK-232 session inside {@link #modem}, for the flows that haven't moved into its driver yet. */
    private volatile HostSession hostSession;
    /** ARQ ch0 text and text+control sends run here in FIFO order so they cannot overtake each other. */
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
    /** One user macro at a time; Host commands and ISS sends share the single Host session. */
    private final AtomicBoolean macroBusy = new AtomicBoolean(false);
    private final MacroFile macroFile;
    private volatile Thread connectThread;
    private final AtomicBoolean connectCancelled = new AtomicBoolean(false);
    /** A modem that didn't connect, its port left open for a monitor window. */
    private volatile ModemDriver retainedModem;

    private volatile boolean tncConnected;
    /** Listen-on-start for this launch. Consumed by the first successful TNC connect. */
    private volatile boolean listenOnStartPending;
    /** Last Host {@code ML} query value, shown after TNC status. Cleared when not connected. */
    private volatile String tncMycall = "";
    /**
     * TNC → XMIT Inhibit: true while XMITOK is OFF. Session-only, never saved. Read from the
     * TNC ({@code XO} query) on connect; cleared when not connected.
     */
    private volatile boolean xmitInhibited;
    private AppMode mode = AppMode.IDLE;

    /**
     * Outbound {@code PG} in progress (no ARQ window yet). Bumped on each new call / cancel /
     * timeout so a stale {@code PG} worker cannot clear a newer attempt.
     */
    private final AtomicInteger callingEpoch = new AtomicInteger(0);
    private volatile boolean calling;
    private volatile String callingCallsign;
    private Timer callingTimer;
    private final List<String> heardCalls = new ArrayList<>();
    private final List<String> mentionedCalls = new ArrayList<>();
    /** Session-only &lt;C&gt;onnect list; not persisted. */
    private final List<String> connectCalls = new ArrayList<>();
    /** Last connect-frame tokens (oldest first), cap {@link CallsignLineParser#CONNECT_WINDOW}. */
    private final List<String> connectFrameRecent = new ArrayList<>();

    /** The modem's last known activity, or null until it says. EDT. */
    private LinkState.Activity lastActivity;
    /**
     * PD bug check is in flight (sending, or armed and waiting for Traffic then Idle).
     * Closing the window does not clear this; a second run waits until Idle or session close.
     */
    private final AtomicBoolean pdBugCheckBusy = new AtomicBoolean(false);
    private final Object pdBugLock = new Object();
    /** Set after the channel-0 data ACK. UBIT samples before this are ignored. */
    private boolean pdBugArmed;
    /** First {@code $34} after arm. Later Traffic pushes do not restart the clock. */
    private boolean pdBugSawTraffic;
    private long pdBugTrafficNanos;
    /** Window was closed; do not paint this run's dwell on a later window. */
    private boolean pdBugDropped;
    /** Saves a new frequency once it settles, so a turn of the wheel is one write. */
    private final Timer frequencySaveTimer = new Timer(1000, e -> saveFrequencyQuietly());

    /**
     * @param configStore the store startup read {@code settings.json} through, so saves keep the
     *                    settings this build doesn't know
     * @param config      the settings startup loaded, after any prompt for missing ones
     * @param modemDrivers the modems to choose from
     */
    public AppController(Path portableRoot, ConfigStore configStore, AppConfig config,
                         ModemDrivers modemDrivers) {
        this.portableRoot = Objects.requireNonNull(portableRoot);
        this.configStore = Objects.requireNonNull(configStore);
        this.macroFile = new MacroFile(configStore.configDir());
        this.config = Objects.requireNonNull(config);
        this.debugLog = new DebugLog(portableRoot);
        this.debugLog.setEnabled(config.isDebugLogEnabled());
        this.modemDrivers = Objects.requireNonNull(modemDrivers);
        this.driverContext = new DriverContext(debugLog, configStore.configDir(), modemDrivers.comPorts(),
                serialTapFanout, this::noteInDebugMonitor);
        this.modemPrompts = new ModemPromptDialogs(this::mainWindow);
        this.tncConnected = false;
        frequencySaveTimer.setRepeats(false);
        loadMonitorLists();
        try {
            new HostCommandIni(configStore.configDir()).ensureFile();
        } catch (IOException e) {
            debugLog.info("Could not create config.ini: " + e.getMessage());
        }
        try {
            macroFile.ensureFile();
        } catch (IOException e) {
            debugLog.info("Could not create macros.ini: " + e.getMessage());
        }
    }

    private void loadMonitorLists() {
        heardCalls.clear();
        mentionedCalls.clear();
        String own = ownCallsign();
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
        for (Buddy buddy : configStore.loadBuddyList()) {
            if (u.equals(buddy.callsign())) {
                return buddy;
            }
        }
        return null;
    }

    /**
     * Insert a new buddy at the top, or update an existing callsign's name in place.
     * @return a warning to keep the dialog open, or null when saved
     */
    public String saveBuddy(String call, String name) {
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
        String cleanName = name == null ? "" : name.trim();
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
            Buddy saved = new Buddy(u, cleanName);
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
            debugLog.info("Could not save buddy: " + e.getMessage());
            return "Could not save buddy.";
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

    private String ownCallsign() {
        String own = config.getCallsign();
        return own == null ? "" : own.trim().toUpperCase(Locale.ROOT);
    }

    public void addSerialByteListener(SerialByteListener listener) {
        if (listener != null) {
            serialTaps.add(listener);
        }
    }

    public void removeSerialByteListener(SerialByteListener listener) {
        serialTaps.remove(listener);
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

    public void openDebugMonitor() {
        runOnEdt(() -> {
            if (debugMonitorWindow == null || !debugMonitorWindow.isDisplayable()) {
                debugMonitorWindow = new DebugMonitorWindow(this);
                debugMonitorWindow.setVisible(true);
            } else {
                debugMonitorWindow.toFront();
            }
        });
    }

    public void onDebugMonitorClosed(DebugMonitorWindow window) {
        if (debugMonitorWindow == window) {
            debugMonitorWindow = null;
        }
        // After a failed/partial connect we may have kept the serial port open for the monitor.
        if (!tncConnected && !isAnyMonitorOpen()) {
            closeRetainedDebugSession();
        }
    }

    public void openStatusMonitor() {
        runOnEdt(() -> {
            if (statusMonitorWindow == null || !statusMonitorWindow.isDisplayable()) {
                statusMonitorWindow = new StatusMonitorWindow(this);
                statusMonitorWindow.setVisible(true);
            } else {
                statusMonitorWindow.toFront();
            }
        });
    }

    public void onStatusMonitorClosed(StatusMonitorWindow window) {
        if (statusMonitorWindow == window) {
            statusMonitorWindow = null;
        }
        if (!tncConnected && !isAnyMonitorOpen()) {
            closeRetainedDebugSession();
        }
    }

    public void openUbit10Monitor() {
        runOnEdt(() -> {
            if (ubit10MonitorWindow == null || !ubit10MonitorWindow.isDisplayable()) {
                ubit10MonitorWindow = new Ubit10MonitorWindow(this);
                ubit10MonitorWindow.setVisible(true);
            } else {
                ubit10MonitorWindow.toFront();
            }
        });
    }

    public void onUbit10MonitorClosed(Ubit10MonitorWindow window) {
        if (ubit10MonitorWindow == window) {
            ubit10MonitorWindow = null;
        }
        if (!tncConnected && !isAnyMonitorOpen()) {
            closeRetainedDebugSession();
        }
    }

    public void openPdBugCheck() {
        runOnEdt(() -> {
            if (pdBugCheckWindow == null || !pdBugCheckWindow.isDisplayable()) {
                pdBugCheckWindow = new PdBugCheckWindow(this);
                String progress = pdBugProgressStatus();
                if (progress != null) {
                    pdBugCheckWindow.holdForInProgress(progress);
                }
                pdBugCheckWindow.setVisible(true);
            } else {
                pdBugCheckWindow.toFront();
            }
        });
    }

    /**
     * Closing the window does not abort the transmission. The in-flight watch stays busy
     * until Idle or the Host session closes, and its dwell is not painted on a new window.
     */
    public void onPdBugCheckClosed(PdBugCheckWindow window) {
        if (pdBugCheckWindow == window) {
            pdBugCheckWindow = null;
        }
        synchronized (pdBugLock) {
            if (pdBugCheckBusy.get()) {
                pdBugDropped = true;
            }
        }
    }

    /**
     * Checkbox-gated PD bug check. Requires an open Host session. Does not refuse an
     * active ARQ or Listen FEC, and does not send {@code PN} or {@code Pt} afterward.
     */
    public void startPdBugCheck() {
        if (!SwingUtilities.isEventDispatchThread()) {
            runOnEdt(this::startPdBugCheck);
            return;
        }
        if (!pdBugCheckBusy.compareAndSet(false, true)) {
            return;
        }
        PdBugCheckWindow window = pdBugCheckWindow;
        HostSession session = hostSession;
        if (window == null || !tncConnected || session == null || !session.isOpen()) {
            pdBugCheckBusy.set(false);
            if (window != null) {
                window.noteNotConnected();
            }
            return;
        }
        synchronized (pdBugLock) {
            pdBugArmed = false;
            pdBugSawTraffic = false;
            pdBugDropped = false;
        }
        byte[] body = new byte[PD_BUG_PAYLOAD_LEN];
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) random.nextInt(0x20, 0x7F);
        }
        byte[] withEnd = new byte[body.length + 1];
        System.arraycopy(body, 0, withEnd, 0, body.length);
        withEnd[body.length] = RECEIVE_CHAR_CTRL_D;
        window.beginRun(new String(body, StandardCharsets.US_ASCII));

        Thread worker = new Thread(() -> {
            try {
                sendHostOk(session, PD_BUG_COMMAND);
                session.sendData(0, withEnd, ARQ_HOST_TIMEOUT_MS);
                debugLog.info("PD bug check sent " + PD_BUG_COMMAND + " + "
                        + PD_BUG_PAYLOAD_LEN + " chars + CTRL-D");
                armPdBugWatch();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failPdBug("PD bug check interrupted.");
            } catch (IOException e) {
                String msg = e.getMessage() == null ? "Host I/O failed" : e.getMessage();
                failPdBug(msg);
            }
        }, "pd-bug-check");
        worker.setDaemon(true);
        worker.start();
    }

    public void openDisplayMonitor() {
        runOnEdt(() -> {
            if (displayMonitorWindow == null || !displayMonitorWindow.isDisplayable()) {
                displayMonitorWindow = new DisplayMonitorWindow(this);
                displayMonitorWindow.setVisible(true);
            } else {
                displayMonitorWindow.toFront();
            }
        });
    }

    public void onDisplayMonitorClosed(DisplayMonitorWindow window) {
        if (displayMonitorWindow == window) {
            displayMonitorWindow = null;
        }
        if (!tncConnected && !isAnyMonitorOpen()) {
            closeRetainedDebugSession();
        }
    }

    private boolean isDebugMonitorOpen() {
        DebugMonitorWindow w = debugMonitorWindow;
        return w != null && w.isDisplayable();
    }

    private boolean isStatusMonitorOpen() {
        StatusMonitorWindow w = statusMonitorWindow;
        return w != null && w.isDisplayable();
    }

    private boolean isUbit10MonitorOpen() {
        Ubit10MonitorWindow w = ubit10MonitorWindow;
        return w != null && w.isDisplayable();
    }

    private boolean isDisplayMonitorOpen() {
        DisplayMonitorWindow w = displayMonitorWindow;
        return w != null && w.isDisplayable();
    }

    /** LED faceplate peek only while TNC → Dev Tools → Display is open. */
    private void refreshDisplayMonitor() {
        DisplayMonitorWindow w = displayMonitorWindow;
        if (w != null && w.isDisplayable()) {
            w.refreshFromHost();
        }
    }

    private boolean isAnyMonitorOpen() {
        return isDebugMonitorOpen() || isStatusMonitorOpen() || isUbit10MonitorOpen()
                || isDisplayMonitorOpen();
    }

    /** After a failed connect: keep the port open if a monitor window is up, otherwise let the modem go. */
    private void retainOrClose(ModemDriver failed) {
        if (!failed.isOpen()) {
            return;
        }
        if (isAnyMonitorOpen()) {
            retainedModem = failed;
            debugLog.info("Keeping serial session open for monitor after connect failure");
        } else {
            failed.close(false);
        }
    }

    private void closeRetainedDebugSession() {
        ModemDriver retained = retainedModem;
        retainedModem = null;
        closeModem(retained, false);
        if (!tncConnected) {
            closeModem(releaseModem(), false);
            debugLog.info("Closed serial session after Debug Monitor closed");
        }
    }

    private static void closeModem(ModemDriver closing, boolean programExit) {
        if (closing != null) {
            closing.close(programExit);
        }
    }

    /** Forgets the connected modem and stops hearing it. The caller closes it, off the EDT. */
    private ModemDriver releaseModem() {
        ModemDriver released = modem;
        ModemEvents events = modemEvents;
        if (events != null) {
            events.release();
        }
        modem = null;
        hostSession = null;
        return released;
    }

    /** Explains traffic that nothing on screen caused. */
    private void noteInDebugMonitor(String note) {
        runOnEdt(() -> {
            if (isDebugMonitorOpen()) {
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

    private static HostSession sessionOf(ModemDriver driver) {
        return driver instanceof Pk232ModemDriver pk232 ? pk232.session() : null;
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

    /** Host {@code ML} query text, or empty when the TNC is not connected. */
    public String tncMycall() {
        return tncMycall == null ? "" : tncMycall;
    }

    public boolean isTncBusy() {
        return tncBusy.get();
    }

    /** True while the TNC's XMITOK is OFF (PTT disabled). False when not connected. */
    public boolean isXmitInhibited() {
        return xmitInhibited;
    }

    public HostSession hostSession() {
        return hostSession;
    }

    /** The connected session, else one left open for a monitor after a failed connect. */
    public HostSession openHostSessionOrNull() {
        HostSession s = hostSession;
        if (s != null && s.isOpen()) {
            return s;
        }
        s = sessionOf(retainedModem);
        return s != null && s.isOpen() ? s : null;
    }

    /**
     * Fire-and-forget framed Host global command for debug monitor.
     * Concatenate mnemonic + payload with no space. Does not wait for a response.
     *
     * @return null on accepted, or error message string
     */
    public String sendDebugHostCommand(String mnemonic, String payload) {
        String cmd = mnemonic == null ? "" : mnemonic.trim();
        if (cmd.length() != 2) {
            return "Host command must be exactly 2 characters.";
        }
        String args = payload == null ? "" : payload.trim();
        String mnemonicAndArgs = cmd + args;

        HostSession session = openHostSessionOrNull();
        if (session == null) {
            return "No open TNC serial session.";
        }
        try {
            session.sendHostCommandFireAndForget(mnemonicAndArgs);
            return null;
        } catch (IOException e) {
            return e.getMessage() == null ? "Host command write failed." : e.getMessage();
        }
    }

    /**
     * Query Host {@code UB10} (Ch. 4 §4.2: no space after mnemonic; query is bit number only).
     * {@code callback} runs on the EDT with {@code true}/{@code false}, or {@code null}
     * if the TNC is offline or the reply could not be parsed.
     */
    public void queryUbit10(Consumer<Boolean> callback) {
        Objects.requireNonNull(callback, "callback");
        HostSession session = openHostSessionOrNull();
        if (session == null) {
            runOnEdt(() -> callback.accept(null));
            return;
        }
        Thread worker = new Thread(() -> {
            Boolean enabled = null;
            try {
                HostSession.CommandResponse response = session.sendCommand("UB10", ARQ_HOST_TIMEOUT_MS);
                enabled = parseUbitEnabled(response.text());
                debugLog.info("UBIT 10 query: " + (enabled == null ? "(unknown)" : enabled));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                debugLog.info("UBIT 10 query interrupted");
            } catch (IOException e) {
                String msg = e.getMessage() == null ? "failed" : e.getMessage();
                debugLog.info("UBIT 10 query failed: " + msg);
            }
            Boolean result = enabled;
            runOnEdt(() -> callback.accept(result));
        }, "ubit10-query");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Read-only peek of 8536 ports B/C (digital LED drive). {@code callback} runs on the EDT.
     * {@link DigitalLedPeek#error} is set when the TNC is offline or the Host round-trip fails.
     */
    public void peekDigitalLeds(Consumer<DigitalLedPeek> callback) {
        Objects.requireNonNull(callback, "callback");
        HostSession session = openHostSessionOrNull();
        if (session == null) {
            runOnEdt(() -> callback.accept(DigitalLedPeek.fail("No open TNC serial session.")));
            return;
        }
        Thread worker = new Thread(() -> {
            DigitalLedPeek result;
            try {
                int[] ports = session.readLedDrivePorts(ARQ_HOST_TIMEOUT_MS);
                DigitalLedState state = DigitalLedState.fromPorts(ports[0], ports[1]);
                debugLog.info(String.format("LED peek B=$%02X C=$%02X", ports[0], ports[1]));
                result = DigitalLedPeek.ok(state);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                debugLog.info("LED peek interrupted");
                result = DigitalLedPeek.fail("LED peek interrupted.");
            } catch (IOException e) {
                String msg = e.getMessage() == null ? "Host I/O failed." : e.getMessage();
                debugLog.info("LED peek failed: " + msg);
                result = DigitalLedPeek.fail(msg);
            }
            DigitalLedPeek done = result;
            runOnEdt(() -> callback.accept(done));
        }, "led-peek");
        worker.setDaemon(true);
        worker.start();
    }

    /** Result of a digital LED port peek. */
    public static final class DigitalLedPeek {
        public final DigitalLedState state;
        public final String error;

        private DigitalLedPeek(DigitalLedState state, String error) {
            this.state = state;
            this.error = error;
        }

        static DigitalLedPeek ok(DigitalLedState state) {
            return new DigitalLedPeek(state, null);
        }

        static DigitalLedPeek fail(String error) {
            return new DigitalLedPeek(null, error);
        }
    }

    /**
     * Set UBIT 10 via Host {@code UB10 ON} / {@code UB10 OFF} (verbose args after a space;
     * Ch. 4 §4.2) and wait for the command reply. {@code onDone} runs on the EDT with
     * {@code null} on success, or an error string.
     */
    public void setUbit10(boolean enabled, Consumer<String> onDone) {
        Objects.requireNonNull(onDone, "onDone");
        HostSession session = openHostSessionOrNull();
        if (session == null) {
            runOnEdt(() -> onDone.accept("No open TNC serial session."));
            return;
        }
        String cmd = enabled ? "UB10 ON" : "UB10 OFF";
        Thread worker = new Thread(() -> {
            String error = null;
            try {
                HostSession.CommandResponse response = session.sendCommand(cmd, ARQ_HOST_TIMEOUT_MS);
                Boolean parsed = parseUbitEnabled(response.text());
                if (!response.ok() && parsed == null) {
                    error = cmd + " failed, status=0x" + Integer.toHexString(response.statusCode);
                } else if (parsed != null && parsed != enabled) {
                    error = "TNC UBIT 10 is still " + (parsed ? "ON" : "OFF") + " after " + cmd + ".";
                } else {
                    debugLog.info("UBIT 10 set " + (enabled ? "ON" : "OFF"));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                error = "UBIT 10 command interrupted.";
            } catch (IOException e) {
                error = e.getMessage() == null ? "Host I/O failed." : e.getMessage();
            }
            String result = error;
            runOnEdt(() -> onDone.accept(result));
        }, "ubit10-set");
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
        if (asked == null || !asked.features().contains(Feature.MAILBOX)) {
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

    /**
     * Host query value after {@code UB}: {@code Y}/{@code ON} or {@code N}/{@code OFF},
     * optionally prefixed by the bit number ({@code 10 ON}).
     */
    static Boolean parseUbitEnabled(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim().toUpperCase(Locale.ROOT);
        if (v.startsWith("UBIT")) {
            v = v.substring(4).trim();
        }
        if (v.startsWith("10")) {
            v = v.substring(2).trim();
        }
        if (v.equals("Y") || v.equals("ON") || v.equals("YES")) {
            return Boolean.TRUE;
        }
        if (v.equals("N") || v.equals("OFF") || v.equals("NO")) {
            return Boolean.FALSE;
        }
        return null;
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

    /** Program callsign, or the TNC {@code MYCALL} when Program is blank. */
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
     * Abort — up to 10 tries of {@code TC}, 500 ms, {@code RC}, 500 ms, then {@code OP}.
     * A decoded OPMODE other than {@code PG} marks the link dead.
     */
    public void arqAbort(ConnectionWindow window) {
        arqAbort(window, null);
    }

    /**
     * Same as {@link #arqAbort(ConnectionWindow, Runnable, Runnable)} with no failure callback.
     * {@code onDone} runs on the EDT after OPMODE shows the link is down, or immediately when
     * there is nothing to abort. Ten failed tries, or an interrupt, do not call {@code onDone}.
     */
    public void arqAbort(ConnectionWindow window, Runnable onDone) {
        arqAbort(window, onDone, null);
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
     * Ten failures paint the banner and leave the link up. {@code onDone} runs on the EDT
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
     * A send that actually transmits, and every Host command, finishes before the next line.
     * A bad mnemonic, a banned mnemonic, a missing TNC, or a failed ACK stops the rest.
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
                    sendMacroHost(line.substring(1).trim());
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
            String msg = cause == null || cause.getMessage() == null ? "Host send failed." : cause.getMessage();
            throw new IOException(msg, cause);
        }
    }

    private void sendMacroHost(String command) throws IOException, InterruptedException {
        HostCommandIni.InitLine parsed = HostCommandIni.parseCommandLine(command);
        if (parsed == null || parsed.invalid()) {
            throw new IOException("Host command needs a 2-character mnemonic.");
        }
        if (parsed.banned()) {
            throw new IOException(parsed.mnemonic() + " is not allowed.");
        }
        if (parsed.extraSpaces()) {
            debugLog.info("Macro host command had extra spaces: " + command);
        }
        if (!tncConnected) {
            throw new IOException("TNC not connected.");
        }
        HostSession session = hostSession;
        if (session == null || !session.isOpen()) {
            throw new IOException("no open Host session.");
        }
        sendHostOk(session, parsed.wire());
    }

    private void noticeWindowLater(ConnectionWindow window, String text) {
        runOnEdt(() -> noticeWindow(window, text));
    }

    /** The ways the selected modem can send FEC, connected or not. */
    public List<FecMode> fecModes() {
        ModemDriver asked = modem;
        return (asked == null ? modemDrivers.create(config.getModem(), driverContext) : asked).fecModes();
    }

    /**
     * Listen FEC / End TX and CQ. The FEC buttons stay locked until the modem says the send is over.
     * Caller paints grey transcript first. FEC / End TX also clears App TX; CQ does not.
     */
    public void sendFec(ConnectionWindow window, String text, String action, FecMode fecMode) {
        if (window == null || window.kind() != ConnectionWindow.Kind.LISTEN) {
            return;
        }
        if (text == null || text.isBlank()) {
            noticeWindow(window, action + " — nothing to send.");
            return;
        }
        ModemDriver asked = modem;
        if (!tncConnected || asked == null) {
            noticeWindow(window, action + " — TNC not connected (transcript only).");
            return;
        }
        if (!fecBusy.compareAndSet(false, true)) {
            noticeWindow(window, action + " — already in progress.");
            return;
        }
        refreshFecControlLocks();
        mode = AppMode.UNPROTO;
        if (mainWindow != null) {
            mainWindow.refreshModeLabel();
        }

        Thread worker = new Thread(() -> {
            String[] detail = {""};
            String failure = attempt(() -> detail[0] = asked.sendFec(text, fecMode));
            if (failure == null) {
                runOnEdt(() -> noticeWindow(window, action + " — sent " + detail[0] + " (grey until TX-empty)."));
                return;
            }
            debugLog.info(action + " failed: " + failure);
            runOnEdt(() -> {
                fecOver();
                if (mode == AppMode.UNPROTO) {
                    boolean listenOn = mainWindow != null && mainWindow.isListenSelected();
                    mode = listenOn ? AppMode.LISTEN : AppMode.IDLE;
                }
                if (mainWindow != null) {
                    mainWindow.refreshModeLabel();
                }
                noticeWindow(window, action + " — " + failure);
            });
        }, "send-fec");
        worker.setDaemon(true);
        worker.start();
    }

    private void fecOver() {
        fecBusy.set(false);
        refreshFecControlLocks();
    }

    /** Asked at connect, because the modem may keep it from last time. False when it can't be told. */
    private boolean readXmitInhibited(ModemDriver asked) {
        if (!asked.features().contains(Feature.XMIT_INHIBIT)) {
            return false;
        }
        boolean[] on = {false};
        String failure = attempt(() -> on[0] = asked.transmitInhibited());
        if (failure != null) {
            debugLog.info("XMIT inhibit not read: " + failure);
        }
        return on[0];
    }

    private void sendHostOk(HostSession session, String mnemonic)
            throws IOException, InterruptedException {
        HostSession.CommandResponse response = session.sendCommand(mnemonic, ARQ_HOST_TIMEOUT_MS);
        if (!response.ok()) {
            throw new IOException(mnemonic + " failed, status=0x"
                    + Integer.toHexString(response.statusCode));
        }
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
        public void stateChanged(LinkState news) {
            if (!released && news.activity() != null) {
                // Timed here, before the wait for the EDT.
                notePdBugActivity(news.activity(), System.nanoTime());
            }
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
        String detail = message == null || message.isBlank() ? "serial read failed" : message;
        debugLog.info("TNC serial connection lost: " + detail);
        ConnectionWindow arq = activeArqWindow;
        if (arq != null && arq.isSessionActive()) {
            markArqDead(arq);
            noticeArq(arq, "ARQ ended — serial port error.");
        }
        stopCallingUi();
        setTncConnected(false);
        Thread closer = new Thread(() -> closeModem(lost, false), "tnc-serial-lost");
        closer.setDaemon(true);
        closer.start();
        JOptionPane.showMessageDialog(mainWindow,
                "TNC serial connection lost: " + detail,
                "TNC connection lost",
                JOptionPane.ERROR_MESSAGE);
    }

    /** Shows news from the modem on the window it concerns. EDT. */
    private void showLinkState(LinkState news) {
        if (news.activity() != null) {
            lastActivity = news.activity();
            ConnectionWindow target = activeLinkWindow();
            if (target != null) {
                target.showActivity(news.activity());
            }
            refreshDisplayMonitor();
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
            failPdBug("Host session closed.");
            fecBusy.set(false);
        }
        runOnEdt(() -> {
            if (mainWindow != null) {
                mainWindow.refreshConnectionState();
            }
            refreshFecControlLocks();
        });
    }

    /**
     * TNC menu Connect: reach the selected modem, check it, and set it up. Runs off the EDT.
     * Begin ARQ calls a station ({@link #requestConnect}).
     */
    public void connectTnc() {
        if (tncConnected) {
            JOptionPane.showMessageDialog(mainWindow,
                    "TNC is already connected.",
                    "PactorRATT_Alpha",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        ModemDriver next = modemDrivers.create(config.getModem(), driverContext);
        String notReady = next.notReady(config);
        if (notReady != null) {
            JOptionPane.showMessageDialog(mainWindow, notReady, "PactorRATT_Alpha",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!tncBusy.compareAndSet(false, true)) {
            return;
        }
        connectCancelled.set(false);
        final ModemDriver retained = retainedModem;
        retainedModem = null;
        if (mainWindow != null) {
            mainWindow.refreshConnectionState();
        }
        final ModemEvents events = new ModemEvents();
        modemEvents = events;

        Thread worker = new Thread(() -> {
            try {
                closeModem(retained, false);
                OpenResult result = next.open(config, modemPrompts, events);
                finishConnect(next, result);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closeModem(next, false);
                if (!connectCancelled.get()) {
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
                finishConnect(next, OpenResult.failed("The modem driver failed: " + e.getMessage()));
            } finally {
                tncBusy.set(false);
                connectThread = null;
                runOnEdt(() -> {
                    if (mainWindow != null) {
                        mainWindow.refreshConnectionState();
                    }
                });
            }
        }, "tnc-connect");
        connectThread = worker;
        worker.setDaemon(true);
        worker.start();
    }

    private void finishConnect(ModemDriver opened, OpenResult result) {
        if (connectCancelled.get()) {
            closeModem(opened, false);
            return;
        }
        if (result.connected()) {
            // Publish on the worker thread before the EDT update so disconnect can see it.
            modem = opened;
            hostSession = sessionOf(opened);
            tncMycall = result.callsign();
            xmitInhibited = readXmitInhibited(opened);
        } else {
            retainOrClose(opened);
        }
        runOnEdt(() -> {
            if (connectCancelled.get()) {
                closeModem(releaseModem(), false);
                setTncConnected(false);
                return;
            }
            switch (result.outcome()) {
                case CONNECTED -> {
                    setTncConnected(true);
                    debugLog.info("TNC connected" + (result.model().isEmpty() ? "" : " (" + result.model() + ")"));
                    if (ubit10MonitorWindow != null && ubit10MonitorWindow.isDisplayable()) {
                        ubit10MonitorWindow.refreshUbit10FromTnc();
                    }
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
                            result.message().isBlank() ? "TNC connection failed." : result.message(),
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

    /** TNC menu Disconnect: let the modem go and clear the connected flag. */
    public void disconnectTnc() {
        disconnectTnc(false);
    }

    /**
     * @param programExit if true, block until the modem is closed.
     */
    private void disconnectTnc(boolean programExit) {
        connectCancelled.set(true);
        Thread worker = connectThread;
        if (worker != null && worker.isAlive()) {
            worker.interrupt();
        }

        final ModemDriver connected = releaseModem();
        final ModemDriver retained = retainedModem;
        retainedModem = null;
        setTncConnected(false);
        tncBusy.set(false);
        stopCallingUi();
        if (mainWindow != null) {
            mainWindow.refreshConnectionState();
        }
        debugLog.info("TNC disconnect requested");

        Thread closer = new Thread(() -> {
            closeModem(connected, programExit);
            closeModem(retained, programExit);
        }, "tnc-disconnect");
        closer.setDaemon(!programExit);
        closer.start();
        if (programExit) {
            try {
                closer.join(6000);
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

    /** Listen inbound line completed (newline after {@code $08}). EDT. */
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
        if (u.equals(ownCallsign())) {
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

    /** Write CQ text, footer, and repeat, and refresh Program settings if it is open. */
    public void saveCqSettings(String canned, String footer, int repeat) {
        config.setCannedCqText(canned);
        config.setCannedCqFooter(footer);
        config.setCqRepeat(repeat);
        saveConfig();
        if (programSettings != null && programSettings.isDisplayable()) {
            programSettings.showSavedCq(
                    config.getCannedCqText(), config.getCannedCqFooter(), config.getCqRepeat());
        }
    }

    /**
     * FEC/Monitor click while the window exists. Stays checked. Minimizes or restores.
     * Does not send {@code Pt}.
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
    }

    /** Saves without a dialog: the wheel would raise one after every turn. Exit saves again and reports. */
    private void saveFrequencyQuietly() {
        try {
            configStore.save(config);
        } catch (IOException e) {
            debugLog.info("Could not save the frequency: " + e.getMessage());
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
        ModemDriver told = modem;
        if (told == null) {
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
        JOptionPane.showMessageDialog(mainWindow, message, "PactorRATT_Alpha",
                JOptionPane.WARNING_MESSAGE);
    }

    /**
     * One {@code OP} when a connection window is created. Paints *w* only if that window
     * is still the active link window when the reply arrives. Later {@code OP} replies
     * do not move the chip.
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
     * Main-window Connect / buddy double-click: send Host {@code PG}+callsign (PTConn) without
     * opening an ARQ window. The window opens on {@code $50} CONNECTED (same path as inbound).
     * If main-window {@code LP:} is checked, prefix {@code !} unless the call already has one.
     * Does not rewrite the callsign field.
     */
    public void requestConnect(String remoteCallsign) {
        if (!tncConnected) {
            JOptionPane.showMessageDialog(mainWindow,
                    "TNC is not connected. Use TNC → Connect after configuring the COM port.",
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
        ModemDriver asked = modem;
        if (asked == null) {
            return;
        }

        int epoch = beginCalling((longPath ? "!" : "") + call, asked.noAnswerSeconds());
        if (listenWindow != null && listenWindow.isDisplayable()) {
            listenWindow.uncheckAway();
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> asked.call(call, longPath));
            if (failure != null) {
                debugLog.info("Call to " + call + " failed: " + failure);
                runOnEdt(() -> failCallingIfCurrent(epoch, "Connect failed: " + failure));
            }
        }, "arq-call");
        worker.setDaemon(true);
        worker.start();
    }

    /** Cancel an outbound call (main-window Cancel, or Abort in the Calling window). */
    public void cancelOutboundCall() {
        if (!calling) {
            return;
        }
        stopCallingUi();
        ModemDriver asked = modem;
        if (asked == null) {
            return;
        }
        Thread worker = new Thread(() -> {
            String failure = attempt(() -> debugLog.info("Call cancel — sent " + asked.cancelCall()));
            if (failure != null) {
                debugLog.info("Call cancel failed: " + failure);
                refreshModemState();
            }
        }, "arq-call-cancel");
        worker.setDaemon(true);
        worker.start();
    }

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
        openArqWindowForLink(peerTitle);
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
        callingCallsign = null;
        if (callingTimer != null) {
            callingTimer.stop();
        }
    }

    /**
     * {@code <call> no answer} on the Calling strip; hide Cancel. Does not Abort.
     * Used for {@code $50 Timeout} while calling and for the 60 s local fallback.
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
     * passed here. No Abort dialog and no Host abort. {@code dispose()} does not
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

    /** Opens the ARQ window after {@code $50} CONNECTED (inbound or outbound). */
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
     * Close the FEC window and uncheck Listen. Does not send {@code Pt}; the TNC
     * is already on the new ARQ link.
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

    /** Offline UI helper: open a Listen/FEC window for layout testing (no Host I/O). */
    public void openPreviewFecWindow() {
        ConnectionWindow preview = new ConnectionWindow(this, ConnectionWindow.Kind.LISTEN, "PREVIEW");
        preview.setSessionActive(false);
        preview.showNotice("Offline preview — TNC not connected. Layout only.");
        preview.setVisible(true);
        deadArqWindows.add(preview);
    }

    /** Dev Tools: the notice a connect shows for firmware that is still in testing. */
    public void previewInTestingNotify() {
        modemPrompts.notice("TNC compatibility", "in testing PK-900  Bugs may be present", 5);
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
        }
    }

    public void shutdown() {
        frequencySaveTimer.stop();
        rememberOpenConnectionBounds();
        disconnectTnc(true);
        arqTxExecutor.shutdownNow();
        if (debugMonitorWindow != null) {
            debugMonitorWindow.dispose();
            debugMonitorWindow = null;
        }
        if (statusMonitorWindow != null) {
            statusMonitorWindow.dispose();
            statusMonitorWindow = null;
        }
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

    /** Status while a check is busy, or null when idle. */
    private String pdBugProgressStatus() {
        synchronized (pdBugLock) {
            if (!pdBugCheckBusy.get()) {
                return null;
            }
            if (pdBugSawTraffic) {
                return "Traffic";
            }
            if (pdBugArmed) {
                return "Waiting for Traffic";
            }
            return "Sending PD1,3…";
        }
    }

    /** Accept UBIT 10 samples only after the channel-0 data ACK. */
    private void armPdBugWatch() {
        boolean waiting;
        synchronized (pdBugLock) {
            if (!pdBugCheckBusy.get()) {
                return;
            }
            pdBugArmed = true;
            waiting = !pdBugSawTraffic && !pdBugDropped;
        }
        if (!waiting) {
            return;
        }
        runOnEdt(() -> {
            boolean stillWaiting;
            synchronized (pdBugLock) {
                stillWaiting = pdBugCheckBusy.get() && pdBugArmed && !pdBugSawTraffic && !pdBugDropped;
            }
            if (!stillWaiting) {
                return;
            }
            PdBugCheckWindow window = pdBugCheckWindow;
            if (window != null) {
                window.setStatus("Waiting for Traffic");
            }
        });
    }

    /**
     * Traffic starts the clock. The next Idle stops it.
     * Samples before arm, and Idle before Traffic, are ignored.
     */
    private void notePdBugActivity(LinkState.Activity activity, long stampNanos) {
        boolean showTraffic = false;
        boolean finished = false;
        boolean dropped = false;
        long dwellMs = 0;
        synchronized (pdBugLock) {
            if (pdBugCheckBusy.get() && pdBugArmed) {
                if (activity == LinkState.Activity.TRAFFIC && !pdBugSawTraffic) {
                    pdBugSawTraffic = true;
                    pdBugTrafficNanos = stampNanos;
                    showTraffic = !pdBugDropped;
                } else if (activity == LinkState.Activity.IDLE && pdBugSawTraffic) {
                    dwellMs = Math.round((stampNanos - pdBugTrafficNanos) / 1_000_000.0);
                    dropped = pdBugDropped;
                    pdBugDropped = false;
                    pdBugArmed = false;
                    pdBugSawTraffic = false;
                    pdBugCheckBusy.set(false);
                    finished = true;
                }
            }
        }
        if (showTraffic) {
            runOnEdt(() -> {
                if (!pdBugCheckBusy.get()) {
                    return;
                }
                PdBugCheckWindow window = pdBugCheckWindow;
                if (window != null) {
                    window.setStatus("Traffic");
                }
            });
        }
        if (finished) {
            long ms = dwellMs;
            boolean wasDropped = dropped;
            runOnEdt(() -> deliverPdBugDwell(ms, wasDropped));
        }
    }

    private void deliverPdBugDwell(long dwellMs, boolean dropped) {
        String verdict = pdBugVerdictText(dwellMs);
        debugLog.info("PD bug check " + verdict + " " + dwellMs + " ms"
                + (dropped ? " (window closed)" : ""));
        PdBugCheckWindow window = pdBugCheckWindow;
        if (window == null) {
            return;
        }
        if (dropped) {
            window.releaseAfterDroppedWatch();
            return;
        }
        window.showVerdict(verdict, pdBugVerdictColor(dwellMs), dwellMs);
    }

    private void failPdBug(String status) {
        boolean ended;
        synchronized (pdBugLock) {
            ended = pdBugCheckBusy.get();
            if (ended) {
                pdBugCheckBusy.set(false);
                pdBugArmed = false;
                pdBugSawTraffic = false;
                pdBugDropped = false;
            }
        }
        if (!ended) {
            return;
        }
        String text = status == null || status.isBlank() ? "Host I/O failed" : status;
        debugLog.info("PD bug check failed: " + text);
        runOnEdt(() -> {
            PdBugCheckWindow window = pdBugCheckWindow;
            if (window != null) {
                window.showFailure(text);
            }
        });
    }

    private static String pdBugVerdictText(long dwellMs) {
        if (dwellMs >= PD_BUG_BUG_MIN_MS && dwellMs <= PD_BUG_BUG_MAX_MS) {
            return "BUG PRESENT";
        }
        if (dwellMs >= PD_BUG_OK_MIN_MS && dwellMs <= PD_BUG_OK_MAX_MS) {
            return "PD OK";
        }
        return "Unexpected Runtime";
    }

    private static Color pdBugVerdictColor(long dwellMs) {
        if (dwellMs >= PD_BUG_BUG_MIN_MS && dwellMs <= PD_BUG_BUG_MAX_MS) {
            return PdBugCheckWindow.bugColor();
        }
        if (dwellMs >= PD_BUG_OK_MIN_MS && dwellMs <= PD_BUG_OK_MAX_MS) {
            return PdBugCheckWindow.okColor();
        }
        return PdBugCheckWindow.unexpectedColor();
    }

    public void runOnEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }
}
