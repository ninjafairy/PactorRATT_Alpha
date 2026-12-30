package com.pactorratt.alpha.app;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.onair.ReportServer;
import com.pactorratt.alpha.radio.Callsign;
import com.pactorratt.alpha.serial.SerialPortService;
import com.pactorratt.alpha.ui.CallsignDialog;
import com.pactorratt.alpha.ui.MainWindow;
import com.pactorratt.alpha.ui.MissingSettingsDialog;
import com.pactorratt.alpha.ui.StartupWarningDialog;
import com.pactorratt.alpha.util.DebugLog;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Entry point. Portable root is the folder containing the uberjar (or {@code user.dir} in an IDE).
 * All program files are read and written under {@code config/} in that folder, except
 * {@code PactorRATT.lock} and {@code PactorRATT.status}, which the launcher looks for beside the jar.
 *
 * <p>Startup order, as Startup order in the launcher's {@code pactorratt-changes.md} describes:
 * <ol>
 * <li>On this thread: take {@code PactorRATT.lock}; if another copy holds it, say so and exit 10.
 * <li>From here until {@code ready}, a failure writes {@code startup-error.log}, shows a short
 *     message, and exits 1 ({@link StartupFailure}).
 * <li>Remove old debug logs, then the startup warning, with {@code waitingForUserInput} on.
 * <li>Set aside an unparseable {@code settings.json}, or prompt for missing on-air and TNC settings.
 * <li>Build the controller and main window with {@code waitingForUserInput} off, so the launcher's
 *     clock catches a hang, and show the window.
 * <li>Once it has painted: write {@code ready}, then listen-on-start and auto-connect.
 * </ol>
 * Cancelling the warning or the prompt exits 0 with nothing written first.
 */
public final class PactorRattAlphaApp {

    /** Exit code for "a copy is already running from this folder". */
    static final int EXIT_ALREADY_RUNNING = 10;

    /** What startup built, or null fields when the user cancelled. */
    private record Started(AppController controller, MainWindow mainWindow) {
        static final Started CANCELLED = new Started(null, null);

        boolean cancelled() {
            return controller == null;
        }
    }

    public static void main(String[] args) {
        run(ModemDrivers.builtIn(SerialPortService::new), ReportServer.PUBLIC, controller -> {
        });
    }

    /**
     * Starts the program.
     *
     * @param modems       the modems to choose from
     * @param reportServer where on-air reports go, when the user has them on
     * @param onStarted    told the controller on the event thread, once the main window is up and before
     *                     auto-connect. Not called when the user cancels or startup fails.
     */
    public static void run(ModemDrivers modems, ReportServer reportServer, Consumer<AppController> onStarted) {
        Path portableRoot = resolvePortableRoot();
        StatusFile status = new StatusFile(portableRoot, BuildInfo.shownBuild().orElse(null));
        // First thing, on this thread: once main returns, a second copy could pass the check before
        // an invokeLater runnable of this one ran.
        boolean locked;
        try {
            locked = InstanceLock.take(portableRoot);
        } catch (Throwable t) {
            setLookAndFeel();
            StartupFailure.fail(t, portableRoot, status);
            return;
        }
        if (!locked) {
            alreadyRunning();
            return;
        }
        SwingUtilities.invokeLater(() -> {
            Started started;
            try {
                started = startUpToMainWindow(portableRoot, status, modems, reportServer);
            } catch (Throwable t) {
                StartupFailure.fail(t, portableRoot, status);
                return;
            }
            if (started.cancelled()) {
                // Outside the catch. The flag stays as it was: the launcher goes by the exit code.
                System.exit(0);
                return;
            }
            onStarted.accept(started.controller());
            // A second turn, so the main window paints before ready.
            SwingUtilities.invokeLater(() -> {
                status.setReady();
                AppController controller = started.controller();
                if (controller.config().isListenOnStart()) {
                    controller.armListenOnStart();
                }
                if (controller.config().isAutoConnectTnc()) {
                    controller.connectTnc();
                }
            });
        });
    }

    /** Runs on the event thread, inside the startup-failure catch. */
    private static Started startUpToMainWindow(Path portableRoot, StatusFile status,
                                               ModemDrivers modems, ReportServer reportServer) {
        setLookAndFeel();
        Path configDir = ConfigStore.configDir(portableRoot);
        DebugLog.sweepOldLogs(configDir);

        ConfigStore configStore = new ConfigStore(portableRoot, modems);
        ConfigStore.LoadResult loaded = configStore.read();
        AppConfig config = loaded.config();

        status.setWaitingForUserInput(true);
        if (!StartupWarningDialog.confirmContinue(Callsign.bare(config.getPactorCallsign()),
                modems.type(config.getModem()).startupWarning())) {
            return Started.CANCELLED;
        }
        status.setWaitingForUserInput(false);

        List<String> notes = new ArrayList<>(loaded.notes());
        boolean saved = false;
        if (loaded.state() == ConfigStore.LoadState.UNPARSEABLE) {
            ConfigStore.SetAside setAside = configStore.setAside();
            notes.add(ConfigStore.SETTINGS_FILE + " couldn't be parsed; set aside: " + setAside);
            status.setWaitingForUserInput(true);
            showSetAsideMessage(setAside);
            status.setWaitingForUserInput(false);
        } else if (loaded.state() == ConfigStore.LoadState.LOADED && !loaded.toPrompt().isEmpty()) {
            status.setWaitingForUserInput(true);
            if (!MissingSettingsDialog.ask(config, loaded, configStore, modems)) {
                return Started.CANCELLED;
            }
            saved = true;
            status.setWaitingForUserInput(false);
        }
        if (config.getPactorCallsign().isEmpty()) {
            status.setWaitingForUserInput(true);
            if (!CallsignDialog.ask(config, configStore, modems)) {
                return Started.CANCELLED;
            }
            saved = true;
            status.setWaitingForUserInput(false);
        }
        if (loaded.state() == ConfigStore.LoadState.LOADED && !loaded.strict() && !saved) {
            // So the launcher's strict reader finds a legal file from the next launch on.
            try {
                configStore.save(config);
                notes.add(ConfigStore.SETTINGS_FILE + " rewritten as strict JSON");
            } catch (IOException e) {
                notes.add("Couldn't rewrite " + ConfigStore.SETTINGS_FILE + " as strict JSON: " + e);
            }
        }

        AppController controller = new AppController(portableRoot, configStore, config, modems, reportServer);
        MainWindow main = new MainWindow(controller);
        controller.setMainWindow(main);
        DebugLog debugLog = controller.debugLog();
        for (String note : notes) {
            debugLog.info(note);
        }
        status.setLog(debugLog::info);
        main.setVisible(true);
        debugLog.info("PactorRATT_Alpha " + BuildInfo.displayBuild()
                + " started (portableRoot=" + portableRoot + ")");
        return new Started(controller, main);
    }

    private static void showSetAsideMessage(ConfigStore.SetAside setAside) {
        String text = switch (setAside) {
            case RENAMED -> "config\\settings.json couldn't be read, so it was set aside as "
                    + "config\\settings.bad.json.\nPactorRATT will start with default settings.";
            case COPIED -> "config\\settings.json couldn't be read, so it was copied to "
                    + "config\\settings.bad.json.\nPactorRATT will start with default settings.";
            case FAILED -> "config\\settings.json couldn't be read or set aside.\n"
                    + "PactorRATT will start with default settings and won't save over it.";
        };
        JOptionPane.showMessageDialog(null, text, "PactorRATT", JOptionPane.WARNING_MESSAGE);
    }

    /** Another copy holds the lock: say so, write nothing else, and exit 10 once the message closes. */
    private static void alreadyRunning() {
        try {
            setLookAndFeel();
            SwingUtilities.invokeAndWait(() -> JOptionPane.showMessageDialog(null,
                    "PactorRATT is already running from this folder.",
                    "PactorRATT", JOptionPane.INFORMATION_MESSAGE));
        } catch (Throwable ignored) {
            // Exit regardless.
        } finally {
            System.exit(EXIT_ALREADY_RUNNING);
        }
    }

    private static void setLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Keep default L&F.
        }
    }

    /**
     * Folder beside the running jar so {@code config/} stays with the program even if cwd differs.
     */
    static Path resolvePortableRoot() {
        try {
            var src = PactorRattAlphaApp.class.getProtectionDomain().getCodeSource();
            if (src != null && src.getLocation() != null) {
                Path p = Path.of(src.getLocation().toURI());
                if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase().endsWith(".jar")) {
                    Path dir = p.getParent();
                    if (dir != null) {
                        return dir.toAbsolutePath().normalize();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
    }

    private PactorRattAlphaApp() {
    }
}
