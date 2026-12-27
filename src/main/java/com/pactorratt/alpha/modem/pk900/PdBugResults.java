package com.pactorratt.alpha.modem.pk900;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the PD bug check found, for each firmware fingerprint, in a small file of the driver's own. A line that
 * can't be read counts as not there, so that firmware is checked again.
 */
public final class PdBugResults {

    public static final String FILE_NAME = "pd-check.txt";

    public enum Result {
        /** The repeat count is ignored. */
        BUG,
        /** It is used. */
        OK,
        /**
         * A check is running, and turned XMIT Inhibit on for it. Found at a connect, it means the program
         * ended before it could turn that off again.
         */
        CHECKING
    }

    private static final String HEADER = """
            # Which PK-900 firmware uses the repeat count of the PD command. PactorRATT checks each firmware once.
            # Delete a line to have that one checked again at the next connect.
            """;

    private final Path file;

    public PdBugResults(Path configDir) {
        file = ModemFolder.in(configDir).resolve(FILE_NAME);
    }

    /** @return null when there is none, or the file can't be read */
    Result of(String fingerprint) {
        try {
            return read().get(fingerprint);
        } catch (IOException e) {
            return null;
        }
    }

    /** @param result null to forget it */
    public void save(String fingerprint, Result result) throws IOException {
        Map<String, Result> all = read();
        if (result == null) {
            all.remove(fingerprint);
        } else {
            all.put(fingerprint, result);
        }
        StringBuilder text = new StringBuilder(HEADER);
        all.forEach((known, was) -> text.append(known).append(" = ").append(was.name().toLowerCase(Locale.ROOT))
                .append('\n'));
        Files.createDirectories(file.getParent());
        Files.writeString(file, text.toString().replace("\n", "\r\n"), StandardCharsets.UTF_8);
    }

    private Map<String, Result> read() throws IOException {
        Map<String, Result> all = new TreeMap<>();
        if (!Files.isRegularFile(file)) {
            return all;
        }
        for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().toList()) {
            String[] part = line.split("=", 2);
            if (line.startsWith("#") || part.length < 2) {
                continue;
            }
            for (Result result : Result.values()) {
                if (result.name().equalsIgnoreCase(part[1].strip())) {
                    all.put(part[0].strip().toUpperCase(Locale.ROOT), result);
                }
            }
        }
        return all;
    }
}
