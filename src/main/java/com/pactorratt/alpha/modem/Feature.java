package com.pactorratt.alpha.modem;

/** What only some modems can do. The program doesn't use an action whose feature a modem doesn't have. */
public enum Feature {
    /** Transmitting can be blocked in the modem itself. */
    XMIT_INHIBIT,
    /** The modem has a mailbox that can answer calls by itself. */
    MAILBOX
}
