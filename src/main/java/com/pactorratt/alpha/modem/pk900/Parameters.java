package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
import com.pactorratt.alpha.modem.ModemParameter.Choice;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.SettingsBackup;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The PK-900's settings for the settings editor: those that matter for Pactor, with the manual's text. Where each
 * radio port has its own, mostly only that of port 1 is shown and changed. Those of the
 * first Pactor firmware first and then what later ones added. What the user wants instead of the TNC's own goes to
 * {@link InitFile}. Once a TNC was connected, the settings its firmware doesn't have are gone from the list.
 */
final class Parameters implements ModemParameters {

    private static final String MANUAL = "manual.txt";
    private static final String FIRST = "First Pactor firmware (March 1993) – ";
    private static final String LATER = "Added in the Gateway firmware (December 1993)";
    /** Those of radio port 1, as chapter 11 of the manual lists them for Pactor. */
    private static final List<Choice> MODEMS = List.of(new Choice("1", "45 baud, 2125/2295 Hz (not recommended)"),
            new Choice("2", "100 baud, 2125/2295 Hz"), new Choice("3", "45 baud, 2110/2310 Hz (not recommended)"),
            new Choice("4", "100 baud, 2110/2310 Hz (recommended)"), new Choice("5", "100 baud, 2125/2550 Hz"),
            new Choice("6", "100 baud, 2125/2975 Hz"), new Choice("7", "100 baud, 1275/2125 Hz"),
            new Choice("9", "2400 baud, 1300/2100 Hz"), new Choice("10", "300 baud, 2110/2310 Hz"),
            new Choice("11", "1200 baud, 1200/2200 Hz"));
    private static final String OURS = "Locked, or set in another window";

    private static final List<Choice> ON_OFF = List.of(new Choice(Setting.ON, ""), new Choice(Setting.OFF, ""));

    private static final List<ModemParameter> ALL = new ArrayList<>();

    static {
        Map<String, String[]> manual = manual();
        String group = FIRST + "modem of radio port 1";
        ALL.add(new ModemParameter(Setting.MODEM, "Modem for Pactor", group, manual.get(Setting.MODEM)[0], MODEMS,
                "one from the list", manual.get(Setting.MODEM)[1], Access.FREE, null));
        risky("The manual recommends 4 for all Pactor. The others have other tones or another speed, and other stations may not "
                + "hear you.");
        String tone = "It only moves what you send. What you hear stays where MODEM has it.";
        add(manual, group, "MARK", "Mark tone sent (Hz)");
        risky(tone);
        add(manual, group, "SPACE", "Space tone sent (Hz)");
        risky(tone);
        group = FIRST + "timing";
        add(manual, group, "ADELAY", "Transmit delay (x 10 ms)");
        add(manual, group, "AUDELAY", "Audio delay (x 10 ms)");
        add(manual, group, Setting.CALL_SECONDS, "Seconds to call before giving up");
        group = FIRST + "speed and errors";
        add(manual, group, Setting.PACTOR_SPEED, "200 baud when conditions allow");
        add(manual, group, "UCMD 0", "Good packets before 200 baud");
        add(manual, group, "UCMD 1", "Bad packets before 100 baud");
        add(manual, group, "UCMD 2", "Tries at 200 baud");
        add(manual, group, "UCMD 3", "Memory ARQ limit (0 is off)");
        add(manual, group, "PTHUFF", "Compression", "None", "Huffman");
        group = FIRST + "signal";
        add(manual, group, "RXREV", "Turn the received signal around");
        add(manual, group, "TXREV", "Turn the sent signal around");
        add(manual, group, "UBIT 17", "Wait for a clear channel");
        risky("The modem only starts sending when the channel is clear. With the threshold set wrong it never starts, and "
                + "PactorRATT can't tell you why.");
        add(manual, group, "SQUELCH", "Squelch line, positive is open");
        risky("It only counts with UBIT 17. The wrong way round, the modem waits while the channel is clear.");
        add(manual, group, "UBIT 0", "Ignore signals too weak for DCD");
        risky("With ON the modem leaves out signals that are too weak for the DCD. With the threshold set wrong, that can be all "
                + "of them.");
        group = FIRST + "text";
        add(manual, group, "ACRRTTY", "New line after (characters sent)");
        add(manual, group, "ALFDISP", "Line feed after each received line");
        add(manual, group, "ERRCHAR", "Character for an error");
        add(manual, group, "UBIT 9", "Answer \"Who are you?\"");
        add(manual, group, "AAB", "That answer");
        group = LATER;
        add(manual, group, "PTROUND", "Listen after FEC");
        group = OURS;
        add(manual, group, Setting.PACTOR_CALLSIGN, "Callsign for Pactor");
        elsewhere("It is Pactor Callsign under Settings → Program. At most " + Calls.MOST + " characters. It stays in the modem.");
        add(manual, group, Setting.CALLSIGN, "Callsign for packet");
        elsewhere("It is Callsign under Settings → Program. It stays in the modem.");
        add(manual, group, Setting.WRAP, "Wrap received text at");
        elsewhere("Set the wrap columns under Settings → Modem.");
        add(manual, group, Setting.RADIO, "Radio ports that are on");
        locked("Pactor only works on radio port 1. Packets on port 2 would come in between.");
        add(manual, group, "WIDESHFT", "Wide shift");
        locked("Pactor needs a shift of 200 Hz.");
        add(manual, group, "ARXTOR", "Change to AMTOR by itself");
        locked("With ON, a signal in AMTOR takes the modem out of Pactor.");
        add(manual, group, "HPOLL", "Wait to be asked for news");
        locked("With ON the modem only speaks when it is asked, and PactorRATT wouldn't hear from it.");
        add(manual, group, "UBIT 10", "Report each change of status");
        locked("With OFF, PactorRATT doesn't learn what the modem is doing.");
        add(manual, group, "UBIT 11", "Report a new link");
        locked("With OFF, PactorRATT doesn't learn that a link is up.");
        add(manual, group, "RECEIVE", "Character that ends sending");
        locked("PactorRATT sends this character to end a link or an FEC send.");
        add(manual, group, "PTOVER", "Character for a changeover");
        locked("PactorRATT sends this character to hand the link over.");
        String character = "PactorRATT takes the usual character out of your text, so that it can't set anything off. Another "
                + "one would get through.";
        add(manual, group, "CWID", "Character for a Morse ID");
        locked(character);
        add(manual, group, "HEREIS", "Character for the answerback");
        locked(character);
        add(manual, group, "TIME", "Character for the time");
        locked(character);
        add(manual, group, "CANLINE", "Character that deletes a line");
        locked(character);
        String unknown = "PactorRATT has no use for it, and nobody has tried yet what the modem sends then in Pactor. It could show up as "
                + "the other station's text.";
        add(manual, group, "EAS", "Echo as sent");
        locked(unknown);
        add(manual, group, "TRACE", "Show raw packets");
        locked(unknown);
        add(manual, group, "WORDOUT", "Send whole words only");
        locked("It makes no difference. PactorRATT always sends whole lines.");
    }

    /**
     * What PactorRATT sets unless the user has chosen something else, by name. The manual recommends {@code MODEM} 4 for
     * all Pactor (11.7.3): 100 baud, 2110/2310 Hz.
     */
    private static final Map<String, String> USUAL = Map.of(Setting.MODEM, "4");

    /**
     * What the rest of the driver counts on, by name. The wrap columns come on top. The reasons are above.
     */
    static final Map<String, String> NEEDED = Map.ofEntries(Map.entry("HPOLL", Setting.OFF), Map.entry("EAS", Setting.OFF),
            Map.entry("WORDOUT", Setting.OFF), Map.entry("TRACE", Setting.OFF), Map.entry("WIDESHFT", Setting.OFF),
            Map.entry("ARXTOR", Setting.OFF), Map.entry("UBIT 10", Setting.ON), Map.entry("UBIT 11", Setting.ON),
            Map.entry("RECEIVE", "$04"), Map.entry("PTOVER", "$1A"), Map.entry("CWID", "$06"), Map.entry("HEREIS", "$02"),
            Map.entry("TIME", "$14"), Map.entry("CANLINE", "$18"), Map.entry(Setting.RADIO, "1/0"));

    private final Path configDir;
    private final InitFile init;

    Parameters(Path configDir) {
        this.configDir = configDir;
        init = new InitFile(configDir);
    }

    // ---- what there is

    /** @param means what 0, 1 and so on mean, if there are only those */
    private static void add(Map<String, String[]> manual, String group, String key, String name, String... means) {
        Setting setting = Setting.named(key);
        List<Choice> choices = new ArrayList<>(setting.kind() == Setting.Kind.SWITCH ? ON_OFF : List.of());
        for (int i = 0; i < means.length; i++) {
            choices.add(new Choice(String.valueOf(i), means[i]));
        }
        String[] section = manual.get(key);
        ALL.add(new ModemParameter(key, name, group, section[0], choices, setting.allowed(), section[1], Access.FREE, null));
    }

    // Each of these is about the one that was added last.

    /** @param why what can go wrong */
    private static void risky(String why) {
        ALL.set(ALL.size() - 1, ALL.getLast().with(Access.RISKY, why));
    }

    private static void locked(String why) {
        ALL.set(ALL.size() - 1, ALL.getLast().with(Access.LOCKED, why));
    }

    private static void elsewhere(String where) {
        ALL.set(ALL.size() - 1, ALL.getLast().with(Access.ELSEWHERE, where));
    }

    /** By name: the factory value and the text. */
    private static Map<String, String[]> manual() {
        try (InputStream in = Parameters.class.getResourceAsStream(MANUAL)) {
            Map<String, String[]> sections = new HashMap<>();
            for (String section : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n")
                    .split("(?m)^== ")) {
                String[] part = section.split("\n", 2);
                String[] head = part[0].split(" = ?", 2);
                if (part.length == 2 && head.length == 2) {
                    sections.put(head[0], new String[] {head[1], part[1].strip()});
                }
            }
            return sections;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Before the first connect it isn't known what the TNC has, so then all of them. */
    @Override
    public List<ModemParameter> all() {
        Map<String, String> seen = lastSeen();
        return seen.isEmpty() ? List.copyOf(ALL) : ALL.stream().filter(shown -> seen.containsKey(shown.key())).toList();
    }

    private static ModemParameter known(String key) {
        return ALL.stream().filter(parameter -> parameter.key().equals(key)).findFirst().orElse(null);
    }

    /** What the user sees for a setting. */
    static String name(String key) {
        ModemParameter known = known(key);
        return known == null ? "" : known.name();
    }

    /** Whether the user can change it. The TNC confirms a change in Host Mode, so it then counts at once. */
    static boolean changeable(String key) {
        ModemParameter known = known(key);
        return known != null && known.changeable();
    }

    // ---- what the user wants

    /** Why a line of the init file can't be used, or null when it can. */
    static String initProblem(String key, String value) {
        ModemParameter known = known(key);
        return known == null ? "PactorRATT has no setting with that name."
                : known.changeable() ? Setting.named(key).wrong(value) : known.why();
    }

    @Override
    public String problem(ModemParameter parameter, String value) {
        if (!parameter.changeable()) {
            return parameter.why();
        }
        String wrong = Setting.named(parameter.key()).wrong(value);
        return wrong == null ? null : parameter.key() + " " + wrong;
    }

    private Map<String, String> lastSeen() {
        try {
            List<SettingsBackup> backups = backups();
            return backups.isEmpty() ? Map.of() : backups.getFirst().values();
        } catch (IOException e) {
            return Map.of();
        }
    }

    @Override
    public String modems(ModemParameter parameter) {
        String has = lastSeen().get(parameter.key());
        // Radio port 2 has its own of some. In these the user sets both.
        return parameter.key().equals(Setting.RADIO) || parameter.key().equals(Setting.CALLSIGN) ? has : Setting.first(has);
    }

    @Override
    public String chosen(ModemParameter parameter) {
        try {
            return init.read(new ArrayList<>()).get(parameter.key());
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public String usual(ModemParameter parameter) {
        return USUAL.getOrDefault(parameter.key(), NEEDED.get(parameter.key()));
    }

    /** All that PactorRATT sets when the user has chosen nothing. */
    static Map<String, String> usual() {
        return USUAL;
    }

    @Override
    public void choose(ModemParameter parameter, String value) throws IOException {
        String problem = value == null ? null : problem(parameter, value);
        if (problem != null) {
            throw new IOException(problem);
        }
        init.set(parameter.key(), value == null ? null : Setting.named(parameter.key()).tidy(value));
    }

    @Override
    public List<SettingsBackup> backups() throws IOException {
        return new Backups(configDir, ModemFolder.NAME).all();
    }
}
