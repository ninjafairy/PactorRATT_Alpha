package com.pactorratt.alpha.config;

import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;

/** One favorite in {@code config/frequencies.txt}. The frequency is its identity; the name may be blank. */
public record SavedFrequency(Frequency frequency, String name) {

    public SavedFrequency {
        name = name == null ? "" : name.trim();
    }

    /** Menu text: {@code 14068.5 kHz   PACTOR calling}. */
    public String label(FrequencyUnit unit) {
        return name.isEmpty() ? frequency.label(unit) : frequency.label(unit) + "   " + name;
    }
}
