package com.pactorratt.alpha.modem;

/**
 * This modem's part of the warning shown at every start. Either may be empty.
 *
 * @param will   follows "It WILL:"
 * @param onExit what to expect of the modem when the program closes
 */
public record StartupWarning(String will, String onExit) {
}
