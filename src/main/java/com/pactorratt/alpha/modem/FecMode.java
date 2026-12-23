package com.pactorratt.alpha.modem;

/**
 * One way a modem can send FEC.
 *
 * @param name     what the user picks
 * @param tip      the modem's own name for it
 * @param standard the one to start with
 */
public record FecMode(String name, String tip, boolean standard) {
}
