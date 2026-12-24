package com.pactorratt.alpha.modem;

import java.util.List;

/**
 * A setting the modem keeps itself, as the settings editor shows it.
 *
 * @param key     the modem's own name for it
 * @param name    what the user sees
 * @param group   what it is listed under
 * @param factory the value of a new modem
 * @param choices the only values, or empty when one is typed
 * @param allowed what may be typed, in words
 * @param manual  what the modem's manual says about it, with where that is
 * @param fixed   why it can't be changed here, or null when it can
 */
public record ModemParameter(String key, String name, String group, String factory, List<Choice> choices,
                             String allowed, String manual, String fixed) {

    /** @param text what it means */
    public record Choice(String value, String text) {
        @Override
        public String toString() {
            return text.isEmpty() ? value : value + " – " + text;
        }
    }

    public ModemParameter {
        choices = List.copyOf(choices);
    }
}
