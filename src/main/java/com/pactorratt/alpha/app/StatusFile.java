package com.pactorratt.alpha.app;

import java.awt.EventQueue;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * {@code PactorRATT.status} beside the jar, which the launcher reads after every launch: its splash
 * closes for good the first time it reads {@code waitingForUserInput=true}, or when it reads
 * {@code ready}. Formats are under PactorRATT's files in the launcher's {@code formats.md}.
 *
 * <p>Every change rewrites the whole file: {@code PactorRATT.status.tmp}, renamed over the real
 * one. A rename refused with access denied or a sharing violation is tried again after 1 second, up
 * to 10 tries; after that, or after any other error, the file is written in place; if that fails
 * too, a note goes to the debug log. Nothing here throws or exits: without the file the launcher
 * only waits longer, and an exit would roll back a build whose only fault was a locked file.
 *
 * <p>Each setter returns only once its write has finished, so a dialog opens only after the flag
 * that pauses the launcher's clock is in the file. On the event thread it waits in a
 * {@link SecondaryLoop}, which keeps dispatching events, so windows paint and respond meanwhile.
 */
public final class StatusFile {

    static final String FILE_NAME = "PactorRATT.status";
    static final String TEMP_NAME = "PactorRATT.status.tmp";
    private static final int RENAME_TRIES = 10;
    private static final long RENAME_RETRY_MS = 1000;

    private final Path file;
    private final Path temp;
    /** Shown form of the build, or null to leave {@code build} out. */
    private final String build;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PactorRATT.status writer");
        t.setDaemon(true);
        return t;
    });

    private boolean ready;
    private boolean waitingForUserInput;

    private final Object logLock = new Object();
    private Consumer<String> log;
    private final List<String> pendingNotes = new ArrayList<>();

    /**
     * @param folder the folder holding the jar, as a sibling of {@code config\}
     * @param build  the build's shown form, or null when PactorRATT doesn't know it
     */
    public StatusFile(Path folder, String build) {
        this.file = folder.resolve(FILE_NAME);
        this.temp = folder.resolve(TEMP_NAME);
        this.build = build;
    }

    /** Turns {@code waitingForUserInput} on or off, and returns once the file says so. */
    public void setWaitingForUserInput(boolean on) {
        String text;
        synchronized (this) {
            waitingForUserInput = on;
            text = render();
        }
        writeAndWait(text);
    }

    /** Sets {@code ready} (with {@code waitingForUserInput} off), and returns once the file says so. */
    public void setReady() {
        String text;
        synchronized (this) {
            ready = true;
            waitingForUserInput = false;
            text = render();
        }
        writeAndWait(text);
    }

    /** Where notes about failed writes go. Notes from before this was set are passed on now. */
    public void setLog(Consumer<String> log) {
        List<String> notes;
        synchronized (logLock) {
            this.log = log;
            notes = new ArrayList<>(pendingNotes);
            pendingNotes.clear();
        }
        for (String note : notes) {
            log.accept(note);
        }
    }

    /** The whole file: CRLF line endings, lower-case booleans, no {@code build} line when unknown. */
    synchronized String render() {
        StringBuilder sb = new StringBuilder();
        if (build != null) {
            sb.append("build=").append(build).append("\r\n");
        }
        sb.append("ready=").append(ready).append("\r\n");
        sb.append("waitingForUserInput=").append(waitingForUserInput).append("\r\n");
        return sb.toString();
    }

    private void writeAndWait(String text) {
        try {
            if (EventQueue.isDispatchThread()) {
                SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
                writer.execute(() -> write(text));
                // Queued behind the write on the same thread. Posting exit through the event queue
                // means it runs inside the loop, so it can't arrive before enter().
                writer.execute(() -> EventQueue.invokeLater(loop::exit));
                loop.enter();
            } else {
                Future<?> done = writer.submit(() -> write(text));
                done.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            note("Waiting for the status write was interrupted");
        } catch (Throwable t) {
            note("Status write failed: " + t);
        }
    }

    /** Runs on the writer thread. Never throws. */
    private void write(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        try {
            Files.write(temp, bytes);
            renameWithRetry();
            return;
        } catch (IOException e) {
            note("Couldn't replace " + FILE_NAME + " (" + e + "); writing it in place");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            note("Status rename interrupted; writing " + FILE_NAME + " in place");
        }
        try {
            Files.write(file, bytes);
        } catch (IOException e) {
            note("Couldn't write " + FILE_NAME + " in place either: " + e);
        }
    }

    private void renameWithRetry() throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (IOException e) {
                if (attempt >= RENAME_TRIES || !isTransient(e)) {
                    throw e;
                }
                Thread.sleep(RENAME_RETRY_MS);
            }
        }
    }

    /**
     * Access denied or a sharing violation, as an antivirus scanner holding the file briefly gives.
     * Decided by the exception's type alone, never its message, which Windows words in the user's
     * language: Java reports a sharing violation as a plain {@link FileSystemException}, so that
     * exact class is retried, but none of its subclasses. The same rule as the launcher's own
     * renames, under Conventions in its {@code formats.md}.
     */
    static boolean isTransient(IOException e) {
        return e instanceof AccessDeniedException || e.getClass() == FileSystemException.class;
    }

    private void note(String message) {
        Consumer<String> target;
        synchronized (logLock) {
            target = log;
            if (target == null) {
                pendingNotes.add(message);
                return;
            }
        }
        target.accept(message);
    }
}
