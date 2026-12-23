package com.pactorratt.alpha.modem.ptc2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/**
 * The settings the driver has changed on the modem, with the modem's own values, in a small file. The modem
 * keeps its settings when it is switched off, so if the program ends without putting them back, the next
 * connect finds them here.
 */
final class ChangedSettings {

    static final String FILE_NAME = "ptc2-restore.txt";

    private static final String HEADER = """
            # Settings PactorRATT has changed on the PTC-II while it is connected: the modem's own value, then
            # PactorRATT's. They are put back at disconnect. If this file is still here, that didn't happen, and the
            # next connect uses it. Don't delete it before then.
            """;

    /** @param own the modem's @param ours what the driver set */
    record Change(String own, String ours) {
    }

    private final Path file;
    private final Map<Setting, Change> changes = new EnumMap<>(Setting.class);

    ChangedSettings(Path configDir) {
        file = configDir.resolve(FILE_NAME);
    }

    /** Reads what the last connection left behind. A line that can't be read counts as not there. */
    static Map<Setting, Change> leftBehind(Path configDir) throws IOException {
        Map<Setting, Change> left = new EnumMap<>(Setting.class);
        Path file = configDir.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return left;
        }
        for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().toList()) {
            String[] part = line.split("\\s+");
            for (Setting setting : Setting.values()) {
                if (part.length == 5 && part[0].equals(setting.command)) {
                    left.put(setting, new Change(part[2], part[4]));
                }
            }
        }
        return left;
    }

    /**
     * The modem's own value, when it shows {@code now}. After a crash it still has ours, so what the file says
     * counts. If it has neither, someone changed it since, or it is another modem.
     */
    static String own(Change left, String now) {
        return left != null && left.ours().equals(now) ? left.own() : now;
    }

    Map<Setting, Change> all() {
        return new EnumMap<>(changes);
    }

    boolean isEmpty() {
        return changes.isEmpty();
    }

    /** Call {@link #save} before changing it on the modem. */
    void add(Setting setting, String own, String ours) {
        changes.put(setting, new Change(own, ours));
    }

    /** It has the modem's own value again. */
    void putBack(Setting setting) {
        changes.remove(setting);
    }

    /** Without changes there is no file. */
    void save() throws IOException {
        if (changes.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        StringBuilder text = new StringBuilder(HEADER);
        changes.forEach((setting, change) -> text.append(setting.command).append(" = ").append(change.own())
                .append(" / ").append(change.ours()).append('\n'));
        Files.createDirectories(file.getParent());
        Files.writeString(file, text.toString().replace("\n", "\r\n"), StandardCharsets.UTF_8);
    }
}
