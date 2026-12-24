package com.pactorratt.alpha.modem;

import java.io.IOException;
import java.util.List;

/**
 * A short connection that only reads and changes the modem's own settings, while the program isn't connected.
 * Its methods block, so never call them on the event thread.
 */
public interface SettingsVisit extends AutoCloseable {

    /**
     * One setting that isn't as in the backup.
     *
     * @param now    what the modem has
     * @param backup what the backup has
     */
    record Difference(String key, String name, String now, String backup) {
    }

    /** Which modem it is, for the user. */
    String modem();

    /** What {@link #restore} could change. */
    List<Difference> differences(SettingsBackup backup);

    /**
     * Changes these on the modem for good, and checks each. Backs up what it has now first.
     *
     * @return those the modem didn't take
     */
    List<Difference> restore(List<Difference> chosen) throws IOException, InterruptedException;

    @Override
    void close();
}
