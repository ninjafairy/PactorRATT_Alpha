package com.pactorratt.alpha.modem.pk232;

import java.util.regex.Pattern;

/**
 * What the firmware takes as callsigns: {@code MYCALL} for packet, and {@code MYPTCALL} and {@code PTCONN} for Pactor. Other
 * modems have other limits, so {@link Pk232Modem} tells the program about these.
 */
final class Calls {

    /** Of one for Pactor, with punctuation, as in {@code K6RFK/ZL}: the most the firmware sends. */
    static final int MOST = 8;

    /** For packet: letters and digits with at least one letter, and an SSID. */
    private static final Pattern PACKET = Pattern.compile("(?=[0-9]*[A-Z])[A-Z0-9]{1,6}(?:-(?:[0-9]|1[0-5]))?");
    private static final String NO_SSID = "-0";

    private Calls() {
    }

    /** Why {@code MYCALL} can't be this, or null when it can. The manual allows only the dash in it. */
    static String packetProblem(String callsign) {
        return PACKET.matcher(callsign).matches() ? null
                : "MYCALL in a PK-232 is one callsign of up to 6 letters and digits, with or without an SSID\n"
                        + "from -0 to -15, such as N7ML or N7ML-5. What else belongs to it, as in N7ML/P, only goes\n"
                        + "into Pactor Callsign. If yours is longer, leave Callsign empty. Pactor doesn't need it.";
    }

    /** Why {@code MYPTCALL} can't be this, or null when it can. The manual allows any punctuation in it. */
    static String pactorProblem(String callsign) {
        return tooLong(callsign) ? "The PK-232 takes at most " + MOST + " characters for Pactor, and this has "
                + callsign.length() + "."
                : callsign.chars().allMatch(c -> c > ' ' && c < 0x7F) ? null
                : "The PK-232 takes letters, digits and punctuation, but no spaces and no accented letters.";
    }

    static boolean tooLong(String callsign) {
        return callsign.length() > MOST;
    }

    /** A callsign for packet as the TNC shows it. It leaves out an SSID of 0. */
    static String asShown(String callsign) {
        return callsign.endsWith(NO_SSID) ? callsign.substring(0, callsign.length() - NO_SSID.length()) : callsign;
    }
}
