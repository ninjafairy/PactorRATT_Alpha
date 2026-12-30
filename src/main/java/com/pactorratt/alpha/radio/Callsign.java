package com.pactorratt.alpha.radio;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Finds the callsign in what a station uses on the air, such as {@code N7ML} in {@code N7ML/P}. */
public final class Callsign {

    /**
     * A prefix, a digit, and a suffix that ends with a letter. {@code KH6} and {@code P} aren't that, which tells the
     * callsign in {@code KH6/N7ML} and {@code N7ML/P} from the rest.
     */
    private static final Pattern WHOLE = Pattern.compile("(?=.?[A-Z])[A-Z0-9]{1,3}[0-9][A-Z0-9]*[A-Z]");
    /** Such as a listener's {@code RS12345}. */
    private static final Pattern UNUSUAL = Pattern.compile("(?=.*[A-Z])(?=.*[0-9])[A-Z0-9]{3,}");
    private static final String BETWEEN = "/";

    private Callsign() {
    }

    /** True for a whole callsign with nothing before or behind it. */
    public static boolean isWhole(String text) {
        return WHOLE.matcher(text).matches();
    }

    /**
     * Only the callsign: without an SSID, a second callsign behind it, {@code /P} or the prefix of another country.
     *
     * @return empty when there is none in it
     */
    public static String bare(String used) {
        List<String> parts = Arrays.asList(tidy(used).split("[^A-Z0-9]+"));
        return parts.stream().filter(Callsign::isWhole).findFirst()
                .or(() -> parts.stream().filter(part -> UNUSUAL.matcher(part).matches()).findFirst())
                .orElse("");
    }

    /**
     * Without what only packet radio has: SSIDs, and the same callsign again for a second radio port. {@code N7ML/P} stays
     * as it is, because that is what the station is called on the air.
     */
    public static String withoutPacketParts(String used) {
        List<String> parts = Arrays.stream(tidy(used).split(BETWEEN, -1))
                .map(part -> part.strip().replaceFirst("-\\d{1,2}$", "")).toList();
        return parts.stream().distinct().count() == 1 ? parts.getFirst() : String.join(BETWEEN, parts);
    }

    private static String tidy(String used) {
        return used == null ? "" : used.strip().toUpperCase(Locale.ROOT);
    }
}
