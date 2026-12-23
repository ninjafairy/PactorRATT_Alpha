package com.pactorratt.alpha.modem;

/**
 * What only some modems can do. The program hides what belongs to a feature a modem doesn't have, and
 * never uses its actions. FEC isn't here: a modem has it when it lists any {@link ModemType#fecModes}.
 */
public enum Feature {
    /** Can listen for other stations. */
    LISTEN,
    /** Can call over the long path. */
    LONG_PATH,
    /** Can take the link while the other end is sending. */
    SEIZE,
    /** Reports stations it hears calling another. */
    CONNECT_FRAMES,
    /** Transmitting can be blocked in the modem itself. */
    XMIT_INHIBIT,
    /** The modem has a mailbox that can answer calls by itself. */
    MAILBOX
}
