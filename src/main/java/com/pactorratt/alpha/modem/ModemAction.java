package com.pactorratt.alpha.modem;

/** What {@link ModemType#how} explains. */
public enum ModemAction {
    CANCEL_CALL,
    LONG_PATH_CALL,
    SEND_THEN_CHANGEOVER,
    CHANGEOVER_NOW,
    SEND_THEN_DISCONNECT,
    DISCONNECT_NOW,
    SEIZE,
    SEND_FEC,
    ABORT,
    TRANSMIT_INHIBIT
}
