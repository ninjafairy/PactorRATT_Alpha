package com.pactorratt.alpha.modem;

import java.io.IOException;
import java.util.List;

/**
 * The settings one kind of modem keeps itself, and what the user wants for them while PactorRATT is connected.
 * Needs no connection, and never blocks for one.
 */
public interface ModemParameters {

    /** In the order to show, with those of a group together. */
    List<ModemParameter> all();

    /**
     * False for a modem that can't show its settings. Then {@link #modems} is always null, there are no backups, and the
     * factory value is what the modem has when the user wants nothing else.
     */
    default boolean modemShowsThem() {
        return true;
    }

    /** What the modem itself had at the last connect, or null when that isn't known. */
    String modems(ModemParameter parameter);

    /** What the user wants instead, or null when the user has chosen nothing. Always null for one that can't be changed. */
    String chosen(ModemParameter parameter);

    /**
     * What PactorRATT sets when the user has chosen nothing, or may choose nothing. Null when it leaves it to the modem,
     * or when that is set in another window.
     */
    default String usual(ModemParameter parameter) {
        return null;
    }

    /**
     * Why this can't be set, in words for the user, or null when it can. That a risky one has to be unlocked first is the
     * editor's business.
     */
    String problem(ModemParameter parameter, String value);

    /**
     * Keeps it for the next connect. {@link ModemDriver#setParameter} is for one that is connected.
     *
     * @param value null to leave it to the modem
     */
    void choose(ModemParameter parameter, String value) throws IOException;

    /** Newest first. One that can't be read isn't there. */
    List<SettingsBackup> backups() throws IOException;
}
