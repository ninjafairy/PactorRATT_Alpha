package com.pactorratt.alpha.modem;

import java.util.List;

/**
 * A setting the modem keeps itself, as the settings editor shows it.
 *
 * @param key     the modem's own name for it
 * @param name    what the user sees
 * @param group   what it is listed under
 * @param factory the value of a new modem, or empty when that isn't said
 * @param choices the only values, or empty when one is typed
 * @param allowed what may be typed, in words, or empty
 * @param manual  what the modem's manual says about it, with where that is; or empty
 * @param access  whether the user may change it
 * @param why     for the user: what can go wrong, why it is locked, or where it is set. Null for {@link Access#FREE}
 */
public record ModemParameter(String key, String name, String group, String factory, List<Choice> choices,
                             String allowed, String manual, Access access, String why) {

    /** Whether the user may change it in the editor. */
    public enum Access {
        /** A matter of taste, or of the radio. PactorRATT may have a default for it. */
        FREE,
        /** PactorRATT works with other values too, but something unexpected can happen. The user has to unlock it first. */
        RISKY,
        /** PactorRATT doesn't work right with another value, or it makes no difference. */
        LOCKED,
        /** In another window. */
        ELSEWHERE
    }

    /** @param text what it means */
    public record Choice(String value, String text) {
        @Override
        public String toString() {
            return text.isEmpty() ? value : value + " – " + text;
        }
    }

    public ModemParameter {
        choices = List.copyOf(choices);
        if ((access == Access.FREE) != (why == null)) {
            throw new IllegalArgumentException(key + " needs a reason, or is free");
        }
    }

    /** By the user, also when it has to be unlocked first. */
    public boolean changeable() {
        return access == Access.FREE || access == Access.RISKY;
    }

    /** The same one, with other rules. @param why as above */
    public ModemParameter with(Access access, String why) {
        return new ModemParameter(key, name, group, factory, choices, allowed, manual, access, why);
    }
}
