package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.modem.pk232.HostCommandIni.InitLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code init.ini}: what PactorRATT uses instead of the TNC's own settings, and the user's own Host commands. Read at
 * every connect. The settings editor writes the settings, and leaves the user's own lines and comments as they are.
 *
 * <p>It replaces {@code config.ini}, whose lines are taken over once, when this file is made.
 */
final class InitFile {

    static final String FILE_NAME = "init.ini";
    private static final String SETTINGS = "[INIT]";
    private static final String COMMANDS = "[COMMANDS]";

    /** With 200 baud and compression on. Every build before this file turned compression off. */
    private static final String NEW_FILE = """
            # Settings PactorRATT uses on the PK-232 instead of its own.
            # They are set at each connect, and the TNC gets its own back at disconnect.
            #
            # Easiest to change under Settings, Modem, Edit modem settings. By hand: one setting on a line, with the name
            # as that window shows it, such as
            #   ADELAY = 4
            # A line that starts with # does nothing.

            [INIT]
            PT200 = ON
            PTHUFF = 1

            # Host commands of your own, sent after that at each connect. One on a line: two letters, exactly as in the
            # manual, then the value, such as
            #   MP 25
            # What they change isn't put back at disconnect, unless it is a setting that the window above shows.
            # OP, MM and AE are left out. If the TNC refuses one, PactorRATT doesn't connect.

            [COMMANDS]
            """;

    private final Path file;
    private final Path former;

    InitFile(Path configDir) {
        file = ModemFolder.in(configDir).resolve(FILE_NAME);
        former = configDir.resolve(HostCommandIni.FILE_NAME);
    }

    Path file() {
        return file;
    }

    void ensure() throws IOException {
        if (Files.exists(file)) {
            return;
        }
        StringBuilder text = new StringBuilder(NEW_FILE);
        for (InitLine line : HostCommandIni.parseInitLines(String.join("\n", ModemFolder.lines(former)))) {
            // The program sets that one itself.
            if (!line.wire().matches("UB10 +(Y|ON|YES)")) {
                text.append(line.original()).append('\n');
            }
        }
        ModemFolder.write(file, text.toString());
    }

    /**
     * What is in it that can be used, by name.
     *
     * @param problems gets a line for the user about each line that can't
     */
    Map<String, String> read(List<String> problems) throws IOException {
        Map<String, String> wanted = new LinkedHashMap<>();
        for (String line : section(SETTINGS)) {
            String[] setting = ModemFolder.setting(line);
            String name = setting == null ? "" : setting[0].toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
            String value = setting == null ? "" : setting[1].strip();
            String problem = setting == null ? "is not a setting and a value, such as ADELAY = 4"
                    : Parameters.initProblem(name, value);
            if (problem == null) {
                wanted.put(name, Setting.named(name).tidy(value));
            } else {
                problems.add(line.strip() + ": " + problem);
            }
        }
        return wanted;
    }

    /** The user's own Host commands. */
    List<InitLine> commands() throws IOException {
        List<InitLine> commands = new ArrayList<>();
        for (String line : section(COMMANDS)) {
            commands.add(HostCommandIni.parseCommandLine(line.strip()));
        }
        return commands;
    }

    private List<String> section(String wanted) throws IOException {
        List<String> lines = new ArrayList<>();
        boolean in = false;
        for (String line : ModemFolder.lines(file)) {
            String text = line.strip();
            if (text.startsWith("[")) {
                in = text.equalsIgnoreCase(wanted);
            } else if (in && !text.isEmpty() && !text.startsWith("#") && !text.startsWith(";")) {
                lines.add(line);
            }
        }
        return lines;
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
                ours = line.strip().equalsIgnoreCase(SETTINGS);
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
            // The comment above the next section stays with that.
            if (ours && !line.isBlank() && !line.strip().startsWith("#")) {
                end = lines.size();
            }
        }
        if (!done) {
            if (end < 0) {
                lines.add(SETTINGS);
                end = lines.size();
            }
            lines.add(end, name + " = " + value);
        }
        ModemFolder.write(file, String.join("\n", lines) + "\n");
    }
}
