package com.pactorratt.alpha.testrig;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The settings of a pretend PK-232. Which there are, what each can be and the factory values are from the tables in the
 * firmware itself ({@code docs/PK232_Pactor_Settings.md}). The answers are as Host Mode's manual says, and as real ones
 * gave them in the recordings: {@code UB10} is answered with {@code UBY}.
 */
final class SimSettings {

    private static final int OK = 0;
    private static final int RANGE = 5;

    /** By Host mnemonic. A number for a UBIT or a UCMD belongs to it. */
    private static final Map<String, String> FACTORY = Map.ofEntries(Map.entry("HP", "Y"), Map.entry("ML", "PK232"),
            Map.entry("Mf", ""), Map.entry("AD", "4"), Map.entry("AQ", "2"), Map.entry("AO", "60"), Map.entry("PB", "Y"),
            Map.entry("UC0", "3"), Map.entry("UC1", "6"), Map.entry("UC2", "2"), Map.entry("UC3", "5"),
            Map.entry("PH", "0"), Map.entry("RX", "N"), Map.entry("TX", "N"), Map.entry("UB17", "N"),
            Map.entry("SQ", "N"), Map.entry("AT", "71"), Map.entry("AI", "Y"), Map.entry("ER", "$5F"),
            Map.entry("UB9", "Y"), Map.entry("AU", ""), Map.entry("Pr", "N"), Map.entry("AA", "0"), Map.entry("EA", "N"),
            Map.entry("WO", "N"), Map.entry("TR", "N"), Map.entry("WI", "N"), Map.entry("Ar", "N"),
            Map.entry("UB10", "N"), Map.entry("UB11", "Y"), Map.entry("RE", "$04"), Map.entry("PV", "$1A"),
            Map.entry("CW", "$06"), Map.entry("HR", "$02"), Map.entry("TM", "$14"), Map.entry("CL", "$18"));
    /** The highest number of each, or the longest text. */
    private static final Map<String, Integer> MOST = Map.ofEntries(Map.entry("AD", 9), Map.entry("AQ", 120),
            Map.entry("AO", 250), Map.entry("UC0", 30), Map.entry("UC1", 30), Map.entry("UC2", 9), Map.entry("UC3", 60),
            Map.entry("PH", 3), Map.entry("AT", 255), Map.entry("AA", 255), Map.entry("AU", 24),
            // Seen on a real 7.0a and 7.2.
            Map.entry("Mf", 8));
    private static final Set<String> TEXTS = Set.of("AU", "Mf");
    /** What the manual says about MYCALL: 6 letters and digits, and an SSID up to 15. */
    private static final Pattern PACKET_CALL = Pattern.compile("(?=\\d*[A-Z])([A-Z0-9]{1,6})(-(?:\\d|1[0-5]))?");

    /** What a PK-900 has besides, or in another way: {@code 2/2} is for radio port 1 and 2. */
    private static final Map<String, String> PK900 = Map.ofEntries(Map.entry("ML", "PK900/PK900"), Map.entry("AQ", "2/2"),
            Map.entry("SQ", "N/N"), Map.entry("RA", "1/2"), Map.entry("Mq", "4/4"), Map.entry("Mk", "2110"),
            Map.entry("Sp", "2310"), Map.entry("UB0", "Y"));
    private static final Map<String, Integer> PK900_MOST = Map.of("RA", 2, "Mq", 12, "Mk", 3000, "Sp", 3000);

    private final Map<String, String> values = new ConcurrentHashMap<>(FACTORY);
    /** What it says OK to without doing anything. */
    final Set<String> stuck = ConcurrentHashMap.newKeySet();
    /** Each command that changed one, in order. */
    final List<String> changes = new CopyOnWriteArrayList<>();

    static SimSettings ofAPk900() {
        SimSettings settings = new SimSettings();
        settings.values.putAll(PK900);
        return settings;
    }

    /** Null when this firmware doesn't have it. */
    String get(String key) {
        return values.get(key);
    }

    void set(String key, String value) {
        values.put(key, value);
    }

    void without(String... keys) {
        values.keySet().removeAll(Set.of(keys));
    }

    Map<String, String> all() {
        return new TreeMap<>(values);
    }

    /** What it answers in Host Mode, without the frame, or null when the command isn't about a setting it has. */
    byte[] answer(String command) {
        String name = command.substring(0, 2);
        String key = name;
        String value = command.substring(2).strip();
        if (name.equals("UB") || name.equals("UC")) {
            String[] part = value.split(" +", 2);
            key = name + part[0];
            value = part.length > 1 ? part[1] : "";
        }
        String has = values.get(key);
        if (has == null) {
            return null;
        }
        if (name.equals("Mf") && command.length() > 2 && value.isEmpty()) {
            // Only a space empties it. The word none becomes the callsign.
            values.put(name, "");
            changes.add(command);
            return new byte[] {'M', 'f', OK};
        }
        if (value.isEmpty()) {
            return (name + (name.equals("Mf") && has.isEmpty() ? "none" : has)).getBytes(StandardCharsets.US_ASCII);
        }
        String wanted = value(key, has, value);
        if (wanted != null && !stuck.contains(key)) {
            values.put(key, wanted);
            changes.add(command);
        }
        return new byte[] {(byte) name.charAt(0), (byte) name.charAt(1), (byte) (wanted == null ? RANGE : OK)};
    }

    private static String value(String key, String has, String value) {
        // In a callsign for Pactor, a slash is only a part of it.
        if (!has.contains("/") || key.equals("Mf")) {
            return one(key, has, value);
        }
        // Without a slash it is only for radio port 1.
        String[] now = has.split("/", 2);
        String[] part = value.split("/", 2);
        String first = part[0].isEmpty() ? now[0] : one(key, now[0], part[0]);
        String second = part.length < 2 ? now[1] : one(key, now[1], part[1]);
        return first == null || second == null ? null : first + "/" + second;
    }

    /** What it makes of a value, or null when it can't take it. */
    private static String one(String key, String has, String value) {
        if (has.equals("Y") || has.equals("N")) {
            return value.matches("Y|YES|ON") ? "Y" : value.matches("N|NO|OFF") ? "N" : null;
        }
        if (has.startsWith("$")) {
            return value.matches("\\$[0-7][0-9A-F]") ? value : null;
        }
        if (key.equals("ML")) {
            Matcher call = PACKET_CALL.matcher(value.toUpperCase());
            return !call.matches() ? null : call.group(2) == null || call.group(2).equals("-0") ? call.group(1) : call.group();
        }
        if (TEXTS.contains(key)) {
            return value.equals("%") ? "" : value.length() > most(key) ? null
                    : key.equals("AU") ? value : value.toUpperCase();
        }
        return value.matches("\\d{1,4}") && Integer.parseInt(value) <= most(key) ? value : null;
    }

    private static int most(String key) {
        return MOST.getOrDefault(key, PK900_MOST.getOrDefault(key, 0));
    }
}
