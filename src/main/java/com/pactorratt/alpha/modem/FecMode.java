package com.pactorratt.alpha.modem;

/**
 * A way to send FEC that has a name of its own to pick.
 *
 * @param tip      the modem's own name for it
 * @param standard the one to start with
 */
public record FecMode(String name, String tip, boolean standard, Fec fec) {
}
