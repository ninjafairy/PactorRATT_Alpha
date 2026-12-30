package com.pactorratt.alpha.modem.ptc2e;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The modem's own settings, all of them, and what the driver has changed. They are in a file for as long as the modem
 * has something that isn't its own, to be loaded back afterwards. The modem keeps its settings when it is switched
 * off, so if the program ends without loading them back, the next connect finds them here.
 */
final class OwnSettings {

    static final String FILE_NAME = "settings-backup-restore";
    /** Of 0.0.122, in the config folder itself. It had only what was changed: {@code NAME = own / ours}. */
    static final String FORMER_FILE_NAME = "ptc2-restore.txt";

    private static final String HEADER = """
            # The PTC-IIe's own settings, to load back when PactorRATT disconnects. If this file is still here without a
            # connection, that didn't happen, and the next connect does it. Don't delete it before then.
            """;
    private static final String OWN = "[MODEM]";
    private static final String OURS = "[CHANGED BY PACTORRATT]";

    /** @param own the modem's @param ours what the driver set */
    record Change(String own, String ours) {
    }

    private final Path file;
    private final Path formerFile;
    private final Map<String, String> own = new LinkedHashMap<>();
    private final Map<String, String> ours = new LinkedHashMap<>();
    /** What the last connection left behind, for as long as the modem's settings haven't been read. */
    private final Map<String, Change> waiting = new LinkedHashMap<>();
    private boolean taken;

    OwnSettings(Path configDir) {
        file = ModemFolder.in(configDir).resolve(FILE_NAME);
        formerFile = configDir.resolve(FORMER_FILE_NAME);
    }

    /**
     * Takes note of what the modem has now. After a crash it still has some of ours, so for those, what the last
     * connection left behind counts, and they are among the {@link #changes} until the modem has its own back. If it
     * has neither, someone changed it since, or it is another modem.
     */
    void take(Map<String, String> now) throws IOException {
        Map<String, Change> left = leftBehind();
        taken = true;
        waiting.clear();
        own.clear();
        ours.clear();
        now.forEach((name, value) -> {
            Change before = left.get(name);
            own.put(name, before != null && before.ours().equals(value) ? before.own() : value);
            change(name, value);
        });
    }

    /**
     * Before {@link #take}: one that has to be changed to read the others at all. Until then, what the last connection
     * left behind stays in the file. For this one it counts as it does there.
     */
    void early(String name, String value, String changed) throws IOException {
        if (own.isEmpty()) {
            waiting.putAll(leftBehind());
        }
        Change before = waiting.remove(name);
        own.put(name, before != null && before.ours().equals(value) ? before.own() : value);
        change(name, changed);
        save();
    }

    /** Whether the modem's settings have been read. */
    boolean taken() {
        return taken;
    }

    /** What the last connection had changed and not loaded back. A line that can't be read counts as not there. */
    Map<String, Change> leftBehind() throws IOException {
        Map<String, Change> left = new LinkedHashMap<>();
        for (String line : ModemFolder.lines(formerFile)) {
            String[] part = line.strip().split("\\s+");
            if (part.length == 5 && part[1].equals("=") && part[3].equals("/")) {
                left.put(part[0], new Change(part[2], part[4]));
            }
        }
        Map<String, String> modems = new LinkedHashMap<>();
        String section = "";
        for (String line : ModemFolder.lines(file)) {
            String[] setting = ModemFolder.setting(line);
            if (setting == null) {
                section = line.startsWith("[") ? line.strip() : section;
            } else if (section.equals(OWN)) {
                modems.put(setting[0], setting[1]);
            } else if (section.equals(OURS) && modems.containsKey(setting[0])) {
                left.put(setting[0], new Change(modems.get(setting[0]), setting[1]));
            }
        }
        return left;
    }

    /** All of them, in the order the modem was asked. */
    Map<String, String> all() {
        return new LinkedHashMap<>(own);
    }

    /** Null when the modem didn't show it in a way that is understood. Then it must not be changed. */
    String own(String name) {
        return own.get(name);
    }

    Map<String, Change> changes() {
        Map<String, Change> changes = new LinkedHashMap<>();
        ours.forEach((name, value) -> changes.put(name, new Change(own.get(name), value)));
        return changes;
    }

    /** Takes note that the modem has or gets this value. Call {@link #save} before changing it on the modem. */
    void change(String name, String value) {
        if (value.equals(own.get(name))) {
            ours.remove(name);
        } else if (own.containsKey(name)) {
            ours.put(name, value);
        }
    }

    /** Leaves no file when the modem has nothing but its own. */
    void save() throws IOException {
        if (ours.isEmpty() && waiting.isEmpty()) {
            done();
            return;
        }
        StringBuilder text = new StringBuilder(HEADER).append('\n').append(OWN).append('\n');
        own.forEach((name, value) -> text.append(ModemFolder.line(name, value)));
        waiting.forEach((name, change) -> text.append(ModemFolder.line(name, change.own())));
        text.append('\n').append(OURS).append('\n');
        ours.forEach((name, value) -> text.append(ModemFolder.line(name, value)));
        waiting.forEach((name, change) -> text.append(ModemFolder.line(name, change.ours())));
        ModemFolder.write(file, text.toString());
        Files.deleteIfExists(formerFile);
    }

    /** The modem has its own settings again, so nothing is left to do. */
    void done() throws IOException {
        if (!waiting.isEmpty()) {
            save();
            return;
        }
        Files.deleteIfExists(file);
        Files.deleteIfExists(formerFile);
    }
}
