package com.pactorratt.alpha.modem.dragon;

import com.pactorratt.alpha.modem.SettingsBackup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The modem's own settings at the last five connects, for when it was reset. 1 is the newest, and each new one
 * moves the others up and drops 5. The three P4dragon models share a folder, and the file says which one it was.
 */
final class Backups {

    static final int KEPT = 5;
    private static final String FILE_NAME = "settings-backup.";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String MADE = "# Made: ";
    private static final String MODEM = "# Modem: ";
    private static final String HEADER = """
            # The P4dragon's own settings, saved by PactorRATT when it connected. To get them back after a reset:
            # Settings, Modem, Edit modem settings, Restore a backup.
            # In CTEXT, # stands for a new line. NAVTEX and SERBAUD are only here to read.
            """;

    private final Path folder;

    /** @param model each kind of modem has its own, because a backup only fits the same kind */
    Backups(Path configDir, String model) {
        folder = ModemFolder.in(configDir).resolveSibling(model);
    }

    private Path file(int number) {
        return folder.resolve(FILE_NAME + number);
    }

    /** @param modem which one it is, for the user */
    void add(String modem, Map<String, String> values) throws IOException {
        StringBuilder text = new StringBuilder(HEADER)
                .append(MADE).append(LocalDateTime.now().format(TIME)).append('\n')
                .append(MODEM).append(modem).append("\n\n");
        values.forEach((name, value) -> text.append(ModemFolder.line(name, value)));
        for (int number = KEPT - 1; number >= 1; number--) {
            if (Files.exists(file(number))) {
                Files.move(file(number), file(number + 1), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        ModemFolder.write(file(1), text.toString());
    }

    /** Newest first. */
    List<SettingsBackup> all() throws IOException {
        List<SettingsBackup> found = new ArrayList<>();
        for (int number = 1; number <= KEPT; number++) {
            Map<String, String> values = new LinkedHashMap<>();
            String made = "";
            String modem = "";
            for (String line : ModemFolder.lines(file(number))) {
                String[] setting = ModemFolder.setting(line);
                if (setting != null) {
                    values.put(setting[0], setting[1]);
                } else if (line.startsWith(MADE)) {
                    made = line.substring(MADE.length()).strip();
                } else if (line.startsWith(MODEM)) {
                    modem = line.substring(MODEM.length()).strip();
                }
            }
            if (!values.isEmpty()) {
                found.add(new SettingsBackup(FILE_NAME + number, made, modem, values));
            }
        }
        return found;
    }
}
