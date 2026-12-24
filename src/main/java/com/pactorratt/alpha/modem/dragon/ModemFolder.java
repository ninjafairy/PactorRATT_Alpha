package com.pactorratt.alpha.modem.dragon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Where this kind of modem has its files: {@code config/modems/P4dragon}, the same for a DR-7000, DR-7400 and DR-7800.
 * All are text with a setting a line.
 */
final class ModemFolder {

    static final String NAME = "P4dragon";

    private ModemFolder() {
    }

    static Path in(Path configDir) {
        return configDir.resolve("modems").resolve(NAME);
    }

    /** Written beside it first, so that a crash in the middle can't leave half a file. */
    static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path fresh = file.resolveSibling(file.getFileName() + ".new");
        Files.writeString(fresh, text.replace("\r\n", "\n").replace("\n", "\r\n"), StandardCharsets.UTF_8);
        Files.move(fresh, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** None when there is no file. Bytes that aren't text are no reason to fail. */
    static List<String> lines(Path file) throws IOException {
        return Files.isRegularFile(file) ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().toList()
                : List.of();
    }

    /** The name and the value of a line such as {@code TXDELAY = 4}, or null when it isn't one. */
    static String[] setting(String line) {
        int equals = line.indexOf('=');
        String text = line.strip();
        if (equals < 1 || text.startsWith("#") || text.startsWith(";") || text.startsWith("[")) {
            return null;
        }
        // Spaces at the end can belong to a connect text.
        String value = line.substring(equals + 1);
        return new String[] {line.substring(0, equals).strip(), value.startsWith(" ") ? value.substring(1) : value};
    }

    static String line(String name, String value) {
        return name + " = " + value + "\n";
    }
}
