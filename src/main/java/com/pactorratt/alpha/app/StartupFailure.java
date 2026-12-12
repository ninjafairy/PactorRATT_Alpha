package com.pactorratt.alpha.app;

import com.pactorratt.alpha.config.ConfigStore;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Ends a start that failed before {@code ready}: writes {@code config\startup-error.log}, shows a
 * short message, and exits with code 1, which tells the launcher to roll a new build back.
 *
 * <p>The launcher discards PactorRATT's output and the debug log is off by default, so the log file
 * is the only record. It replaces any earlier one, so it is about this start. If {@code config\}
 * can't be written, it goes beside the jar, where a failed start's copy still picks it up.
 */
final class StartupFailure {

    static final String LOG_NAME = "startup-error.log";

    private StartupFailure() {
    }

    /**
     * Never returns.
     *
     * @param status the status file, to turn {@code waitingForUserInput} on before the message, so
     *               the launcher's clock waits while the user reads it; null to leave it alone
     */
    static void fail(Throwable failure, Path portableRoot, StatusFile status) {
        try {
            String where = writeLog(failure, portableRoot);
            showMessage(failure, where, status);
        } catch (Throwable ignored) {
            // Exit regardless.
        } finally {
            System.exit(1);
        }
    }

    /** Writes the log and returns where it went, as the message names it, or null if nowhere. */
    private static String writeLog(Throwable failure, Path portableRoot) {
        String text = report(failure);
        try {
            Path configDir = ConfigStore.configDir(portableRoot);
            Files.createDirectories(configDir);
            Files.writeString(configDir.resolve(LOG_NAME), text, StandardCharsets.UTF_8);
            return "config\\" + LOG_NAME;
        } catch (Throwable ignored) {
            // Try beside the jar.
        }
        try {
            Files.writeString(portableRoot.resolve(LOG_NAME), text, StandardCharsets.UTF_8);
            return LOG_NAME + " in PactorRATT's folder";
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String report(Throwable failure) {
        StringWriter trace = new StringWriter();
        failure.printStackTrace(new PrintWriter(trace));
        return "PactorRATT couldn't start.\r\n"
                + "Time: " + OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) + "\r\n"
                + "Build: " + BuildInfo.displayBuild() + "\r\n"
                + "Java: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor")
                + ") at " + System.getProperty("java.home") + "\r\n"
                + "\r\n"
                + trace.toString().replace("\r\n", "\n").replace("\n", "\r\n");
    }

    private static void showMessage(Throwable failure, String where, StatusFile status) {
        Runnable show = () -> {
            if (status != null) {
                status.setWaitingForUserInput(true);
            }
            String reason = failure.getMessage();
            if (reason == null || reason.isBlank()) {
                reason = failure.getClass().getSimpleName();
            }
            reason = reason.strip();
            String text = "PactorRATT couldn't start: " + reason + (reason.endsWith(".") ? "" : ".")
                    + (where == null ? "" : " Details are in " + where + ".");
            JOptionPane.showMessageDialog(null, text, "PactorRATT", JOptionPane.ERROR_MESSAGE);
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                show.run();
            } else {
                SwingUtilities.invokeAndWait(show);
            }
        } catch (Throwable ignored) {
            // Swing itself failed: exit without the message.
        }
    }
}
