package com.pactorratt.alpha.modem;

/**
 * What a connected modem puts on the air, for on-air reports.
 *
 * @param centerHz     the middle of its two tones, as sound. The radio adds it to the dial frequency on USB
 * @param highestLevel the highest Pactor level a link can reach with what the modem is set to, from 1 to 4
 */
public record OnAirSignal(int centerHz, int highestLevel) {

    public OnAirSignal {
        highestLevel = Math.clamp(highestLevel, 1, 4);
    }
}
