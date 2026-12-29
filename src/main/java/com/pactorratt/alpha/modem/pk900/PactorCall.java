package com.pactorratt.alpha.modem.pk900;

import java.util.Arrays;
import java.util.Locale;

/**
 * What the firmware takes as a callsign for Pactor ({@code MYPTCALL}, {@code PTCONN}). Other modems have other limits, so
 * this is checked here and not where the callsign is typed.
 */
final class PactorCall {

    /** With punctuation, as in {@code K6RFK/ZL}: what the DSP-2232's manual says. The PK-900's gives no number. */
    static final int MOST = 8;

    private PactorCall() {
    }

    /**
     * One callsign for {@code N7ML/N7ML}, the way {@code MYCALL} takes one for each radio port. An SSID makes no
     * difference, and goes too. Anything else with a slash, such as {@code N7ML/P}, stays as it is.
     */
    static String single(String callsign) {
        String typed = callsign == null ? "" : callsign.strip().toUpperCase(Locale.ROOT);
        String[] parts = Arrays.stream(typed.split("/", -1)).map(PactorCall::withoutSsid).toArray(String[]::new);
        return parts.length > 1 && !parts[0].isEmpty() && Arrays.stream(parts).allMatch(parts[0]::equals)
                ? parts[0] : typed;
    }

    private static String withoutSsid(String part) {
        return part.strip().replaceFirst("-\\d{1,2}$", "");
    }

    static boolean tooLong(String callsign) {
        return callsign.length() > MOST;
    }
}
