package com.pactorratt.alpha.modem;

/** One box to fill in for {@link ModemDriver#sendTyped}. @param columns how wide it is */
public record CommandBox(String label, int columns) {
}
