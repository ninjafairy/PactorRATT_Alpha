package com.pactorratt.alpha.logging;

import java.util.Set;

/**
 * The logging program chosen in Program settings. Each one gets its own Log QSO window, because each
 * wants its own fields and formats.
 */
public enum LoggingProgram {
    NONE("none", "None"),
    DXKEEPER("dxkeeper", "DXKeeper");

    /** The values kept in {@code settings.json}. */
    public static final Set<String> KEYS = Set.of(NONE.key, DXKEEPER.key);

    private final String key;
    private final String label;

    LoggingProgram(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() {
        return key;
    }

    /** The program for a stored key. {@link #NONE} for one this build doesn't know. */
    public static LoggingProgram ofKey(String key) {
        for (LoggingProgram program : values()) {
            if (program.key.equals(key)) {
                return program;
            }
        }
        return NONE;
    }

    /** The name shown in the dropdown. */
    @Override
    public String toString() {
        return label;
    }
}
