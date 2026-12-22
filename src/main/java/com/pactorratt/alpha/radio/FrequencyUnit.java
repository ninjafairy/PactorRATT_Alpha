package com.pactorratt.alpha.radio;

import java.util.Set;

/**
 * How frequencies are typed and shown. Only the screen changes: a {@link Frequency} is always kept
 * in kHz.
 */
public enum FrequencyUnit {
    KHZ("kHz", 0),
    MHZ("MHz", 3);

    /** The {@code frequencyUnit} values in {@code settings.json}. */
    public static final Set<String> SUFFIXES = Set.of(KHZ.suffix, MHZ.suffix);

    private final String suffix;
    /** Places the decimal point moves left from kHz. */
    private final int shift;

    FrequencyUnit(String suffix, int shift) {
        this.suffix = suffix;
        this.shift = shift;
    }

    public String suffix() {
        return suffix;
    }

    int shift() {
        return shift;
    }

    public FrequencyUnit other() {
        return this == KHZ ? MHZ : KHZ;
    }

    /** The unit with this suffix. Anything unknown is {@link #KHZ}. */
    public static FrequencyUnit ofSuffix(String suffix) {
        return MHZ.suffix.equals(suffix) ? MHZ : KHZ;
    }
}
