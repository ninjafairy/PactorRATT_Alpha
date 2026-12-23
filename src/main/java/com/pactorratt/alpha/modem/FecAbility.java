package com.pactorratt.alpha.modem;

import java.util.List;

/**
 * How a modem can send FEC.
 *
 * @param modes  the named ways, in the order to show them, one of them standard. Empty when it can't send FEC.
 * @param custom every way the user may put together under {@link #CUSTOM}. Empty when there is no such choice.
 */
public record FecAbility(List<FecMode> modes, List<Fec> custom) {

    /** What the user picks to use their own. No {@link FecMode} may have this name. */
    public static final String CUSTOM = "Custom";
    public static final FecAbility NONE = new FecAbility(List.of(), List.of());

    public FecAbility {
        modes = List.copyOf(modes);
        custom = List.copyOf(custom);
    }

    /** False when it can't send FEC at all. */
    public boolean any() {
        return !modes.isEmpty();
    }

    public FecMode standard() {
        return modes.stream().filter(FecMode::standard).findFirst().orElseThrow();
    }

    public boolean allows(Fec fec) {
        return custom.contains(fec) || modes.stream().anyMatch(mode -> mode.fec().equals(fec));
    }

    /**
     * The custom way that {@link Fec#saved} gave this text for, or the standard one if it isn't offered. Null
     * when it can't send FEC.
     */
    public Fec customFrom(String saved) {
        return !any() ? null : custom.stream().filter(fec -> fec.saved().equals(saved)).findFirst().orElseGet(() -> standard().fec());
    }

    /** What to send for a picked name. The standard one if this modem doesn't have it. */
    public Fec picked(String name, Fec own) {
        if (CUSTOM.equals(name) && custom.contains(own)) {
            return own;
        }
        return modes.stream().filter(mode -> mode.name().equals(name)).findFirst().orElseGet(this::standard).fec();
    }
}
