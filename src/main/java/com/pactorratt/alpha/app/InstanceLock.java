package com.pactorratt.alpha.app;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@code PactorRATT.lock} beside the jar, as Lock files in the launcher's {@code formats.md}
 * describes. Taken first thing in {@code main}, on the thread that called it, and held until the
 * process exits; Windows releases it then, even after a crash, so there is no shutdown hook.
 *
 * <p>Opened with {@link RandomAccessFile}, never through {@code java.nio.file}, which would let
 * other programs delete it while it is held.
 */
final class InstanceLock {

    static final String FILE_NAME = "PactorRATT.lock";

    // Held until the process exits; static so nothing collects and closes them earlier.
    private static RandomAccessFile file;
    private static FileLock lock;

    private InstanceLock() {
    }

    /**
     * Takes the lock in {@code folder}.
     *
     * @return true if this process now holds it, false if another copy does
     * @throws IOException for any other failure, such as a read-only folder or a full disk: a
     *         failed start, not a running copy
     */
    static boolean take(Path folder) throws IOException {
        Path path = folder.resolve(FILE_NAME);
        RandomAccessFile opened;
        try {
            opened = new RandomAccessFile(path.toFile(), "rw");
        } catch (FileNotFoundException e) {
            if (isSharingViolation(path)) {
                return false;
            }
            throw e;
        }
        FileLock taken;
        try {
            taken = opened.getChannel().tryLock();
        } catch (OverlappingFileLockException e) {
            // This JVM already holds it.
            taken = null;
        } catch (IOException | RuntimeException e) {
            closeQuietly(opened);
            throw e;
        }
        if (taken == null) {
            closeQuietly(opened);
            return false;
        }
        file = opened;
        lock = taken;
        return true;
    }

    /**
     * Whether a failed open of an existing lock file was a sharing violation: another program has it
     * open without sharing. Java reports every open failure the same way, with a message in the
     * user's language, so this asks instead whether the file could be written at all. If it could,
     * only another holder explains the failure; a read-only file or folder is a failed start.
     */
    private static boolean isSharingViolation(Path path) {
        return Files.isRegularFile(path) && Files.isWritable(path);
    }

    private static void closeQuietly(RandomAccessFile f) {
        try {
            f.close();
        } catch (IOException ignored) {
            // Nothing more to do.
        }
    }
}
