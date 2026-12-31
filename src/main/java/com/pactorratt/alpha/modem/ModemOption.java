package com.pactorratt.alpha.modem;

import java.util.List;
import java.util.Map;

/**
 * Something the user can set for one modem. The settings window and the startup prompt are built from
 * these, and {@code settings.json} keeps the values.
 *
 * @param key        its name in {@code settings.json}. Never change one: it is in users' files.
 * @param formerKey  an older name, read when {@code key} isn't there and dropped at the next save; or null
 * @param label      what the user sees in front of it. Options that follow each other can share one.
 * @param beside     what the user sees behind it, such as a unit. For {@code SWITCH}, what ticking it does. May be empty.
 * @param choices    for {@code CHOICE}, the only values; for {@code NUMBER}, ones to offer, or empty
 * @param names      what the user sees instead of a choice, for those that aren't meant to be read
 * @param standard   the value until the user picks one. Null leaves it to the modem, which then keeps what it
 *                   has: see {@link ModemType#modemsOwn}.
 * @param asked      true when a wrong value could change what goes on the air or how the modem is talked
 *                   to. The user is then asked at startup when the saved one is missing or unreadable.
 * @param connection true for how the modem is reached. Changing it ends a connection.
 */
public record ModemOption<T>(String key, String formerKey, String label, String beside, String tip, Kind kind,
                             List<T> choices, Map<T, String> names, T standard, boolean asked, boolean connection) {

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
        names = Map.copyOf(names);
    }

    private static <T> ModemOption<T> of(String key, String label, String beside, Kind kind, List<T> choices, T standard) {
        return new ModemOption<>(key, null, label, beside, "", kind, choices, Map.of(), standard, false, false);
    }

    public static ModemOption<String> comPort(String key, String label) {
        return of(key, label, "", Kind.COM_PORT, List.of(), "");
    }

    public static ModemOption<String> choice(String key, String label, List<String> choices, String standard) {
        return of(key, label, "", Kind.CHOICE, choices, standard);
    }

    public static ModemOption<String> text(String key, String label, String standard) {
        return of(key, label, "", Kind.TEXT, List.of(), standard);
    }

    /** @param offered values to pick from, though any whole number will do; may be empty */
    public static ModemOption<Integer> number(String key, String label, List<Integer> offered, int standard) {
        return of(key, label, "", Kind.NUMBER, offered, standard);
    }

    /** A whole number that the modem keeps itself until the user sets one. */
    public static ModemOption<Integer> leftToModem(String key, String label) {
        return of(key, label, "", Kind.NUMBER, List.of(), null);
    }

    /** @param does what happens when it is ticked */
    public static ModemOption<Boolean> onOff(String key, String label, String does, boolean standard) {
        return of(key, label, does, Kind.SWITCH, List.of(), standard);
    }

    public ModemOption<T> withTip(String tip) {
        return new ModemOption<>(key, formerKey, label, beside, tip, kind, choices, names, standard, asked, connection);
    }

    public ModemOption<T> withUnit(String unit) {
        return new ModemOption<>(key, formerKey, label, unit, tip, kind, choices, names, standard, asked, connection);
    }

    /** The user sees these instead of the values. */
    public ModemOption<T> shownAs(Map<T, String> names) {
        return new ModemOption<>(key, formerKey, label, beside, tip, kind, choices, names, standard, asked, connection);
    }

    public ModemOption<T> formerly(String formerKey) {
        return new ModemOption<>(key, formerKey, label, beside, tip, kind, choices, names, standard, asked, connection);
    }

    public ModemOption<T> askedWhenMissing() {
        return new ModemOption<>(key, formerKey, label, beside, tip, kind, choices, names, standard, true, connection);
    }

    public ModemOption<T> ofConnection() {
        return new ModemOption<>(key, formerKey, label, beside, tip, kind, choices, names, standard, asked, true);
    }

    /** A value as the user sees it. */
    public String shown(Object value) {
        String name = value == null ? "" : names.get(value);
        return name == null ? value.toString() : name;
    }
}
