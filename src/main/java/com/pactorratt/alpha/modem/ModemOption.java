package com.pactorratt.alpha.modem;

import java.util.List;

/**
 * Something the user can set for one modem. The settings window and the startup prompt are built from
 * these, and {@code settings.json} keeps the values.
 *
 * @param key        its name in {@code settings.json}. Never change one: it is in users' files.
 * @param formerKey  an older name, read when {@code key} isn't there and dropped at the next save; or null
 * @param choices    for {@code CHOICE}, the only values; for {@code NUMBER}, ones to offer, or empty
 * @param standard   the value until the user picks one. Null leaves it to the modem, which then keeps what it
 *                   has: see {@link ModemType#modemsOwn}.
 * @param asked      true when a wrong value could change what goes on the air or how the modem is talked
 *                   to. The user is then asked at startup when the saved one is missing or unreadable.
 * @param connection true for how the modem is reached. Changing it ends a connection.
 */
public record ModemOption<T>(String key, String formerKey, String label, String tip, Kind kind,
                             List<T> choices, T standard, boolean asked, boolean connection) {

    public enum Kind {
        /** A {@code String}, with the PC's COM ports to pick from. */
        COM_PORT,
        /** A {@code String} out of {@link #choices}. */
        CHOICE,
        TEXT,
        /** A whole {@code Integer}. */
        NUMBER,
        /** A {@code Boolean}. */
        SWITCH
    }

    public ModemOption {
        choices = List.copyOf(choices);
    }

    public static ModemOption<String> comPort(String key, String label) {
        return new ModemOption<>(key, null, label, "", Kind.COM_PORT, List.of(), "", false, false);
    }

    public static ModemOption<String> choice(String key, String label, List<String> choices, String standard) {
        return new ModemOption<>(key, null, label, "", Kind.CHOICE, choices, standard, false, false);
    }

    public static ModemOption<String> text(String key, String label, String standard) {
        return new ModemOption<>(key, null, label, "", Kind.TEXT, List.of(), standard, false, false);
    }

    /** @param offered values to pick from, though any whole number will do; may be empty */
    public static ModemOption<Integer> number(String key, String label, List<Integer> offered, int standard) {
        return new ModemOption<>(key, null, label, "", Kind.NUMBER, offered, standard, false, false);
    }

    /** A whole number that the modem keeps itself until the user sets one. */
    public static ModemOption<Integer> leftToModem(String key, String label) {
        return new ModemOption<>(key, null, label, "", Kind.NUMBER, List.of(), null, false, false);
    }

    public static ModemOption<Boolean> onOff(String key, String label, boolean standard) {
        return new ModemOption<>(key, null, label, "", Kind.SWITCH, List.of(), standard, false, false);
    }

    public ModemOption<T> withTip(String tip) {
        return new ModemOption<>(key, formerKey, label, tip, kind, choices, standard, asked, connection);
    }

    public ModemOption<T> formerly(String formerKey) {
        return new ModemOption<>(key, formerKey, label, tip, kind, choices, standard, asked, connection);
    }

    public ModemOption<T> askedWhenMissing() {
        return new ModemOption<>(key, formerKey, label, tip, kind, choices, standard, true, connection);
    }

    public ModemOption<T> ofConnection() {
        return new ModemOption<>(key, formerKey, label, tip, kind, choices, standard, asked, true);
    }
}
