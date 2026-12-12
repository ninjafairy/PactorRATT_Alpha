package com.pactorratt.alpha.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusFileTest {

    @TempDir
    Path folder;

    private byte[] status() throws IOException {
        return Files.readAllBytes(folder.resolve(StatusFile.FILE_NAME));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void writesTheWholeFileWithCrlfAndNoByteOrderMark() throws IOException {
        StatusFile status = new StatusFile(folder, "0.0.116");

        status.setWaitingForUserInput(true);
        assertArrayEquals(bytes("build=0.0.116\r\nready=false\r\nwaitingForUserInput=true\r\n"), status());

        status.setWaitingForUserInput(false);
        assertArrayEquals(bytes("build=0.0.116\r\nready=false\r\nwaitingForUserInput=false\r\n"), status());

        status.setWaitingForUserInput(true);
        status.setReady();
        assertArrayEquals(bytes("build=0.0.116\r\nready=true\r\nwaitingForUserInput=false\r\n"), status());

        assertFalse(Files.exists(folder.resolve(StatusFile.TEMP_NAME)));
    }

    @Test
    void leavesBuildOutWhenItIsUnknown() throws IOException {
        new StatusFile(folder, null).setWaitingForUserInput(true);
        assertArrayEquals(bytes("ready=false\r\nwaitingForUserInput=true\r\n"), status());
    }

    @Test
    void retriesOnlyAccessDeniedAndSharingViolations() {
        assertTrue(StatusFile.isTransient(new AccessDeniedException("x")));
        assertTrue(StatusFile.isTransient(new FileSystemException("x", null,
                "The process cannot access the file because it is being used by another process")));
        // Decided by type, not text: a non-English or missing reason is still retried.
        assertTrue(StatusFile.isTransient(new FileSystemException("x", null,
                "Der Prozess kann nicht auf die Datei zugreifen, da sie von einem anderen Prozess verwendet wird")));
        assertTrue(StatusFile.isTransient(new FileSystemException("x")));
        assertFalse(StatusFile.isTransient(new NoSuchFileException("x")));
        assertFalse(StatusFile.isTransient(new FileAlreadyExistsException("x")));
        assertFalse(StatusFile.isTransient(new DirectoryNotEmptyException("x")));
        assertFalse(StatusFile.isTransient(new IOException("disk full")));
    }
}
