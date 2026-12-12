package com.pactorratt.alpha.app;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The lock is held until the test JVM exits, so these use their own temp folders rather than
 * {@code @TempDir}, which couldn't delete a held lock file on Windows.
 */
class InstanceLockTest {

    @Test
    void secondTakeInTheSameFolderSeesItHeld() throws IOException {
        Path folder = Files.createTempDirectory("ptr-lock-");
        assertTrue(InstanceLock.take(folder));
        assertFalse(InstanceLock.take(folder));
        assertTrue(Files.exists(folder.resolve(InstanceLock.FILE_NAME)));
    }

    @Test
    void readOnlyLockFileIsAFailedStartNotARunningCopy() throws IOException {
        Path folder = Files.createTempDirectory("ptr-lock-ro-");
        Path lock = Files.createFile(folder.resolve(InstanceLock.FILE_NAME));
        lock.toFile().setReadOnly();
        try {
            assertThrows(IOException.class, () -> InstanceLock.take(folder));
        } finally {
            lock.toFile().setWritable(true);
        }
    }
}
