package com.pactorratt.alpha.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugLogTest {

    @TempDir
    Path configDir;

    @Test
    void sweepKeepsTheNewestTenDebugLogsAndNothingElseIsTouched() throws IOException {
        Instant now = Instant.now();
        for (int i = 0; i < 15; i++) {
            // debug-00 is the newest, debug-14 the oldest; names don't sort by age on purpose.
            Path log = configDir.resolve(String.format("debug-%02d.log", i));
            Files.writeString(log, "x");
            Files.setLastModifiedTime(log, FileTime.from(now.minus(i, ChronoUnit.MINUTES)));
        }
        Path errorLog = configDir.resolve("startup-error.log");
        Path other = configDir.resolve("other.log");
        Path settings = configDir.resolve("settings.json");
        for (Path p : new Path[] {errorLog, other, settings}) {
            Files.writeString(p, "keep");
            Files.setLastModifiedTime(p, FileTime.from(now.minus(1, ChronoUnit.DAYS)));
        }

        DebugLog.sweepOldLogs(configDir);

        for (int i = 0; i < 15; i++) {
            Path log = configDir.resolve(String.format("debug-%02d.log", i));
            assertEquals(i < DebugLog.KEEP_LOGS, Files.exists(log), log.getFileName().toString());
        }
        assertTrue(Files.exists(errorLog));
        assertTrue(Files.exists(other));
        assertTrue(Files.exists(settings));
        try (Stream<Path> files = Files.list(configDir)) {
            assertEquals(13, files.count());
        }
    }

    @Test
    void sweepOfAMissingFolderDoesNothing() {
        Path missing = configDir.resolve("nope");
        DebugLog.sweepOldLogs(missing);
        assertFalse(Files.exists(missing));
    }
}
