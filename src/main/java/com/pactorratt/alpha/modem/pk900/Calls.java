package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.radio.Callsign;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What the firmware takes as callsigns: {@code MYCALL} for packet, and {@code MYPTCALL} and {@code PTCONN} for Pactor. Other
 * modems have other limits, so {@link Pk900Modem} tells the program about these.
 */
final class Calls {

    /**
     * Of one for Pactor, with punctuation, as in {@code K6RFK/ZL}: what the DSP-2232's manual says. The PK-900's gives no
     * number.
     */
    static final int MOST = 8;

    /** For packet: letters and digits with at least one letter, and an SSID. */
    private static final Pattern PACKET = Pattern.compile("(?=[0-9]*[A-Z])[A-Z0-9]{1,6}(?:-(?:[0-9]|1[0-5]))?");
    private static final Pattern SSID = Pattern.compile("-\\d+$");
    private static final String NO_SSID = "-0";
    /** Between the callsigns of radio port 1 and 2. */
    private static final String PORTS = "/";

    private Calls() {
    }

    /**
     * Why {@code MYCALL} can't be this, or null when it can. The manual allows only the dash in a callsign, and one for each
     * radio port. So the TNC would take {@code K6RFK/ZL} for two callsigns.
     */
    static String packetProblem(String callsign) {
        List<String> ports = List.of(callsign.split(PORTS, -1));
        boolean fits = ports.size() <= 2 && ports.stream().allMatch(port -> PACKET.matcher(port).matches());
        boolean two = ports.stream().allMatch(port -> Callsign.isWhole(SSID.matcher(port).replaceFirst("")));
        return fits && (ports.size() == 1 || two) ? null
                : "MYCALL in a PK-900 is one callsign, or one for each radio port with a slash between them,\n"
                        + "such as N7ML, N7ML-5 or N7ML/N7ML-1. Each has up to 6 letters and digits, with or without\n"
                        + "an SSID from -0 to -15. What else belongs to it, as in N7ML/P, only goes into Pactor Callsign.\n"
                        + "If yours is longer, leave Callsign empty. Pactor doesn't need it.";
    }

    /** Why {@code MYPTCALL} can't be this, or null when it can. The manual allows any punctuation in it. */
    static String pactorProblem(String callsign) {
        return tooLong(callsign) ? "The PK-900 takes at most " + MOST + " characters for Pactor, and this has "
                + callsign.length() + "."
                : callsign.chars().allMatch(c -> c > ' ' && c < 0x7F) ? null
                : "The PK-900 takes letters, digits and punctuation, but no spaces and no accented letters.";
    }

    static boolean tooLong(String callsign) {
        return callsign.length() > MOST;
    }

    /** A callsign for packet as the TNC shows it. It leaves out an SSID of 0. */
    static String asShown(String callsign) {
        return Arrays.stream(callsign.split(PORTS, -1))
                .map(port -> port.endsWith(NO_SSID) ? port.substring(0, port.length() - NO_SSID.length()) : port)
                .collect(Collectors.joining(PORTS));
    }
}
