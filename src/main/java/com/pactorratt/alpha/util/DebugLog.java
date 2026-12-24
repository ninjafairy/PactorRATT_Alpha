package com.pactorratt.alpha.util;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Per-launch debug log under portable {@code config/}. Toggleable. {@link #sweepOldLogs} keeps the
 * newest {@value #KEEP_LOGS} at every start.
 */
public final class DebugLog implements AutoCloseable {

    /** How many {@code debug-*.log} files a start leaves in {@code config/}. */
    public static final int KEEP_LOGS = 10;

    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter LINE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final Path logFile;
    private static final Consumer<String> NOBODY = message -> {
    };
    private Consumer<String> copy = NOBODY;
    private PrintWriter out;
    private boolean enabled;

    public DebugLog(Path portableRoot) {
        String name = "debug-" + LocalDateTime.now().format(FILE_TS) + ".log";
        this.logFile = portableRoot.resolve("config").resolve(name);
    }

    public Path logFile() {
        return logFile;
    }

    /**
     * Keeps the newest {@value #KEEP_LOGS} files matching {@code debug-*.log} in {@code configDir},
     * by last-modified time, and deletes the rest. Every other file is left alone. Run at every
     * start, whether logging is on or off, before this start's log is opened. Never throws.
     */
    public static void sweepOldLogs(Path configDir) {
        if (configDir == null || !Files.isDirectory(configDir)) {
            return;
        }
        record Log(Path path, FileTime modified) {
        }
        List<Log> logs = new ArrayList<>();
        try (DirectoryStream<Path> found = Files.newDirectoryStream(configDir, "debug-*.log")) {
            for (Path path : found) {
                try {
                    if (Files.isRegularFile(path)) {
                        logs.add(new Log(path, Files.getLastModifiedTime(path)));
                    }
                } catch (IOException ignored) {
                    // Skip a file that can't be read.
                }
            }
        } catch (IOException | RuntimeException ignored) {
            return;
        }
        logs.sort(Comparator.comparing(Log::modified).reversed());
        for (int i = KEEP_LOGS; i < logs.size(); i++) {
            try {
                Files.deleteIfExists(logs.get(i).path());
            } catch (IOException ignored) {
                // Try again next start.
            }
        }
    }

    public synchronized void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (enabled && out == null) {
            try {
                Files.createDirectories(logFile.getParent());
                out = new PrintWriter(Files.newBufferedWriter(logFile, StandardCharsets.UTF_8), true);
                writeLine("INFO", "Debug log opened");
            } catch (IOException e) {
                this.enabled = false;
            }
        }
    }

    public synchronized boolean isEnabled() {
        return enabled;
    }

    public synchronized void info(String message) {
        copy.accept(message);
        writeLine("INFO", message);
    }

    /** Also gets every {@link #info}, whether this log is on or off, until {@link #stopCopying}. */
    public synchronized void copyTo(Consumer<String> other) {
        copy = other;
    }

    /** Does nothing when someone else gets them by now. */
    public synchronized void stopCopying(Consumer<String> other) {
        if (copy == other) {
            copy = NOBODY;
        }
    }

    public synchronized void host(String direction, String detail) {
        writeLine("HOST-" + direction, detail);
    }

    private void writeLine(String level, String message) {
        if (!enabled || out == null) {
            return;
        }
        out.println(LocalDateTime.now().format(LINE_TS) + " [" + level + "] " + message);
    }

    @Override
    public synchronized void close() {
        if (out != null) {
            writeLine("INFO", "Debug log closed");
            out.close();
            out = null;
        }
    }
}
