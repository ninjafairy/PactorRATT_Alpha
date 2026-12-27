package com.pactorratt.alpha.modem.dxp38;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code init.ini}: what PactorRATT uses instead of the modem's standard settings. Read at every connect. The settings
 * editor writes it, and leaves the user's own lines and comments as they are.
 */
final class InitFile {

    static final String FILE_NAME = "init.ini";
    private static final String SECTION = "[INIT]";

    private static final String NEW_FILE = """
            # Settings PactorRATT uses on the DXP38 instead of the standard ones.
            # They are set at each connect. The modem forgets them when it is switched off.
            #
            # Easiest to change under Settings, Modem, Edit modem settings. By hand: one setting on a line, with the name
            # as that window shows it, such as
            #   MAX UP = 4
            # A line that starts with # does nothing.

            [INIT]
            """;

    private final Path file;

    InitFile(Path configDir) {
        file = ModemFolder.in(configDir).resolve(FILE_NAME);
    }

    void ensure() throws IOException {
        if (!Files.exists(file)) {
            ModemFolder.write(file, NEW_FILE);
        }
    }

    /**
     * What is in it that can be used, by name.
     *
     * @param problems gets a line for the user about each line that can't
     */
    Map<String, String> read(List<String> problems) throws IOException {
        Map<String, String> wanted = new LinkedHashMap<>();
        boolean ours = false;
        for (String line : ModemFolder.lines(file)) {
            String text = line.strip();
            if (text.startsWith("[")) {
                ours = text.equalsIgnoreCase(SECTION);
                continue;
            }
            if (!ours || text.isEmpty() || text.startsWith("#") || text.startsWith(";")) {
                continue;
            }
            String[] setting = ModemFolder.setting(line);
            String name = setting == null ? "" : setting[0].toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
            String value = setting == null ? "" : setting[1].strip().replaceAll("\\s+", " ");
            String problem = setting == null ? "is not a setting and a value, such as MAX UP = 4"
                    : Parameters.initProblem(name, value);
            if (problem == null) {
                wanted.put(name, Setting.tidy(value));
            } else {
                problems.add(text + ": " + problem);
            }
        }
        return wanted;
    }

    /** @param value null to take it out */
    void set(String name, String value) throws IOException {
        ensure();
        List<String> lines = new ArrayList<>();
        boolean ours = false;
        int end = -1;
        boolean done = value == null;
        for (String line : ModemFolder.lines(file)) {
            if (line.strip().startsWith("[")) {
                ours = line.strip().equalsIgnoreCase(SECTION);
            }
            String[] setting = ours ? ModemFolder.setting(line) : null;
            if (setting != null && setting[0].replaceAll("\\s+", " ").equalsIgnoreCase(name)) {
                if (done) {
                    continue;
                }
                line = name + " = " + value;
                done = true;
            }
            lines.add(line);
            if (ours && !line.isBlank()) {
                end = lines.size();
            }
        }
        if (!done) {
            if (end < 0) {
                lines.add(SECTION);
                end = lines.size();
            }
            lines.add(end, name + " = " + value);
        }
        ModemFolder.write(file, String.join("\n", lines) + "\n");
    }
}
