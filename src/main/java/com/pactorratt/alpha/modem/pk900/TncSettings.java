package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.modem.pk900.OwnSettings.Change;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the TNC's own settings at a connect, changes them for the time of the connection, and puts them back. All in
 * Host Mode, where the TNC shows a setting when it is asked without a value.
 *
 * <p>Which settings a TNC has depends on its firmware, and two versions can have the same date, so the TNC is asked for
 * each. One it doesn't know is left out everywhere.
 */
final class TncSettings {

    /** They took up to 240 ms on a real one. */
    private static final long TIMEOUT_MS = 1000;
    private static final int TRIES = 3;
    private static final int UNKNOWN_COMMAND = 0x07;

    private final HostSession session;
    private final DebugLog debugLog;
    private final Path configDir;
    private final OwnSettings settings;
    /** What the TNC has at the moment, as far as the driver knows. */
    private final Map<String, String> now = new LinkedHashMap<>();
    /** What a command of the user's may have changed, or one that was cut short. */
    private final Set<Setting> suspects = new LinkedHashSet<>();

    TncSettings(HostSession session, DebugLog debugLog, Path configDir) {
        this.session = session;
        this.debugLog = debugLog;
        this.configDir = configDir;
        settings = new OwnSettings(configDir);
    }

    /**
     * Reads all of them. Changes nothing on the TNC.
     *
     * @return false when the firmware has no Pactor
     */
    boolean read() throws IOException, InterruptedException {
        long started = System.nanoTime();
        if (ask(Setting.named(Setting.PACTOR_SPEED)) == null) {
            return false;
        }
        now.clear();
        for (Setting setting : Setting.ALL) {
            String value = ask(setting);
            if (value != null) {
                now.put(setting.key(), value);
            }
        }
        settings.take(now);
        debugLog.info(now.size() + " settings read in " + (System.nanoTime() - started) / 1_000_000 + " ms: " + now);
        return true;
    }

    /** @param tnc which one it is, for the user */
    void backUp(String tnc) throws IOException {
        new Backups(configDir, ModemFolder.NAME).add(tnc, settings.all());
    }

    /** What a crash left on the TNC goes back, before anything is changed again. */
    void putBackLeftovers() throws IOException, InterruptedException {
        Set<String> left = settings.changes().keySet();
        if (!left.isEmpty()) {
            debugLog.info("Not put back last time: " + String.join(", ", left) + ". Done now.");
            putBack();
        }
    }

    /** What the TNC itself has. */
    Map<String, String> own() {
        return settings.all();
    }

    boolean has(String key) {
        return now.containsKey(key);
    }

    /**
     * Sets these for the time of the connection. Those the TNC doesn't have are left out.
     *
     * @return those it didn't take, with what it has instead
     */
    Map<String, String> use(Map<String, String> wanted) throws IOException, InterruptedException {
        // First, so that the next connect can put them back if the program ends in the middle.
        for (Setting setting : Setting.ALL) {
            if (wanted.containsKey(setting.key()) && now.containsKey(setting.key())) {
                settings.change(setting.key(), setting.with(wanted.get(setting.key()), now.get(setting.key())));
            }
        }
        settings.save();
        Map<String, String> refused = new LinkedHashMap<>();
        for (Setting setting : Setting.ALL) {
            String key = setting.key();
            String value = wanted.get(key);
            if (value == null || !now.containsKey(key)) {
                continue;
            }
            value = setting.with(value, now.get(key));
            if (!value.equals(now.get(key)) && !set(setting, value)) {
                refused.put(key, now.get(key));
                settings.change(key, now.get(key));
            }
        }
        if (!refused.isEmpty()) {
            settings.save();
        }
        return refused;
    }

    /**
     * Changes one for the time of the connection.
     *
     * @param value null for the TNC's own
     * @return what the TNC has now, or null when it doesn't have the setting
     */
    String change(String key, String value) throws IOException, InterruptedException {
        String wanted = value == null ? settings.own(key) : value;
        if (wanted == null) {
            return null;
        }
        use(Map.of(key, wanted));
        return now.get(key);
    }

    /** What the TNC has at the moment. */
    Map<String, String> now() {
        return Map.copyOf(now);
    }

    /** A command of the user's is about to go out. What it may change is looked at before the settings go back. */
    void suspect(String command) {
        Setting changed = command.length() > 2 ? Setting.of(command) : null;
        if (changed != null && now.containsKey(changed.key())) {
            suspects.add(changed);
        }
    }

    /** Gives the TNC its own settings again. The file goes once all is back, and otherwise stays for the next connect. */
    void putBack() throws IOException, InterruptedException {
        for (Setting suspect : List.copyOf(suspects)) {
            String value = ask(suspect);
            if (value != null) {
                now.put(suspect.key(), value);
                settings.change(suspect.key(), value);
            }
        }
        suspects.clear();
        boolean all = true;
        Map<String, Change> changes = settings.changes();
        List<Setting> order = new ArrayList<>(Setting.ALL);
        // HPOLL is last: once it is on, the TNC only reports something when it is asked.
        Collections.rotate(order, -1);
        for (Setting setting : order) {
            Change change = changes.get(setting.key());
            if (change == null) {
                continue;
            }
            String own = change.own();
            if (setting.kind() == Setting.Kind.CALLSIGN && own.isEmpty()) {
                // There is no way to empty one, and nothing of the TNC's is lost.
                debugLog.info(setting.key() + " was empty and stays " + now.get(setting.key()));
            } else if (!own.equals(now.get(setting.key())) && !set(setting, own)) {
                debugLog.info(setting.key() + " is " + now.get(setting.key()) + " and should be " + own);
                all = false;
                continue;
            }
            settings.change(setting.key(), own);
        }
        if (all) {
            settings.done();
        } else {
            settings.save();
        }
    }

    /** Sets one for good. @return true when the TNC has it now */
    boolean keep(String key, String value) throws IOException, InterruptedException {
        boolean taken = set(Setting.named(key), value);
        settings.take(now);
        return taken;
    }

    // ---- the TNC

    /** @return what the TNC has, or null when it doesn't have the setting or can't be understood */
    private String ask(Setting setting) throws IOException, InterruptedException {
        IOException failure = null;
        for (int tries = 1; tries <= TRIES; tries++) {
            try {
                HostSession.CommandResponse answer = session.sendCommand(setting.host(), TIMEOUT_MS);
                if (answer.statusCode == UNKNOWN_COMMAND && answer.data.length == 0) {
                    debugLog.info("This firmware has no " + setting.key());
                    return null;
                }
                String value = setting.read(answer.text());
                if (value != null) {
                    return value;
                }
                debugLog.info(setting.key() + " not understood: " + answer.text());
                failure = null;
            } catch (IOException e) {
                debugLog.info(setting.key() + " not read (try " + tries + "): " + Pk900ModemDriver.reason(e));
                failure = e;
            }
        }
        if (failure != null) {
            throw failure;
        }
        return null;
    }

    /** Sets it and looks what the TNC made of it. */
    private boolean set(Setting setting, String value) throws IOException, InterruptedException {
        // Until it was looked at again, it isn't known what the TNC has.
        suspects.add(setting);
        HostSession.CommandResponse answer = session.sendCommand(setting.command(value), TIMEOUT_MS);
        if (!answer.ok()) {
            debugLog.info(setting.command(value) + " refused, status 0x" + Integer.toHexString(answer.statusCode));
        }
        String has = ask(setting);
        if (has != null) {
            now.put(setting.key(), has);
        }
        suspects.remove(setting);
        return value.equals(has);
    }
}
