package com.pactorratt.alpha.modem;

/**
 * What a modem is doing, as far as it has said. Any part is null when it isn't known, or, in an event,
 * when there is no news about it.
 *
 * @param modeName the modem's mode in its own words, for messages
 */
public record LinkState(Mode mode, String modeName, Role role, Activity activity, Speed speed) {

    public enum Mode {
        STANDBY,
        LISTEN,
        FEC,
        /** Calling or linked. */
        ARQ,
        /** Something that isn't Pactor. */
        OTHER
    }

    /** Which end of an ARQ link is sending. */
    public enum Role { ISS, IRS }

    public enum Activity {
        STANDBY,
        /** Listening for other stations, and none is heard. */
        LISTENING,
        PHASING, CHANGEOVER, IDLE, TRAFFIC, ERROR, REQUEST, SYNC
    }

    /** @param label what to show, such as {@code 100} */
    public record Speed(String label, int bitsPerSecond) {
    }

    public static final LinkState UNKNOWN = new LinkState(null, null, null, null, null);

    /** News of the activity alone. */
    public static LinkState of(Activity activity) {
        return new LinkState(null, null, null, activity, null);
    }
}
