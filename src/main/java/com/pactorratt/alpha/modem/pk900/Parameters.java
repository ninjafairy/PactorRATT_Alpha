package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.modem.ModemParameter;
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
 * radio port has its own, only that of port 1 is shown and changed. Those of the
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
    private static final String OURS = "Set by PactorRATT";

    private static final List<Choice> ON_OFF = List.of(new Choice(Setting.ON, ""), new Choice(Setting.OFF, ""));

    private static final List<ModemParameter> ALL = new ArrayList<>();

    static {
        Map<String, String[]> manual = manual();
        String group = FIRST + "modem of radio port 1";
        ALL.add(new ModemParameter(Setting.MODEM, "Modem for Pactor", group, manual.get(Setting.MODEM)[0], MODEMS,
                "one from the list", manual.get(Setting.MODEM)[1], null));
        add(manual, group, "MARK", "Mark tone sent (Hz)");
        add(manual, group, "SPACE", "Space tone sent (Hz)");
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
        add(manual, group, "PTHUFF", "Compression", "None", "Huffman", "Reserved", "Reserved");
        group = FIRST + "signal";
        add(manual, group, "RXREV", "Turn the received signal around");
        add(manual, group, "TXREV", "Turn the sent signal around");
        add(manual, group, "UBIT 17", "Wait for a clear channel");
        add(manual, group, "SQUELCH", "Squelch line, positive is open");
        add(manual, group, "UBIT 0", "Ignore signals too weak for DCD");
        group = FIRST + "text";
        add(manual, group, "ACRRTTY", "New line after (characters sent)");
        add(manual, group, "ALFDISP", "Line feed after each received line");
        add(manual, group, "ERRCHAR", "Character for an error");
        add(manual, group, "UBIT 9", "Answer \"Who are you?\"");
        add(manual, group, "AAB", "That answer");
        group = LATER;
        add(manual, group, "PTROUND", "Listen after FEC");

        String talk = "PactorRATT needs this one to talk to the TNC, so it sets it itself while connected.";
        String needed = "PactorRATT handles this itself, so the TNC has to have it like this while connected.";
        String character = "PactorRATT sends this character to the TNC, so it has to be the standard one while connected.";
        group = OURS;
        fixed(group, Setting.PACTOR_CALLSIGN, "Callsign for Pactor", "Set your callsign under Settings → Program. At most "
                + PactorCall.MOST + " characters.");
        fixed(group, Setting.RADIO, "Radio ports that are on", "Pactor only works on radio port 1. Port 2 is off while "
                + "connected, so that packets can't come in between.");
        fixed(group, Setting.WRAP, "Wrap received text at", "Set the wrap columns under Settings → Modem.");
        fixed(group, "EAS", "Echo as sent", needed);
        fixed(group, "WORDOUT", "Send whole words only", needed);
        fixed(group, "TRACE", "Show raw packets", needed);
        fixed(group, "WIDESHFT", "Wide shift", "Pactor needs a shift of 200 Hz, so this is off while connected.");
        fixed(group, "ARXTOR", "Change to AMTOR by itself", "PactorRATT needs the TNC in Pactor, so this is off while "
                + "connected.");
        fixed(group, "HPOLL", "Wait to be asked for news", talk);
        fixed(group, "UBIT 10", "Report each change of status", talk);
        fixed(group, "UBIT 11", "Report a new link", talk);
        fixed(group, "RECEIVE", "Character that ends sending", character);
        fixed(group, "PTOVER", "Character for a changeover", character);
        fixed(group, "CWID", "Character for a Morse ID", character);
        fixed(group, "HEREIS", "Character for the answerback", character);
        fixed(group, "TIME", "Character for the time", character);
        fixed(group, "CANLINE", "Character that deletes a line", character);
    }

    /**
     * What PactorRATT sets unless the user has chosen something else, by name. The manual recommends {@code MODEM} 4 for
     * all Pactor (11.7.3): 100 baud, 2110/2310 Hz.
     */
    private static final Map<String, String> USUAL = Map.of(Setting.MODEM, "4");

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
        ALL.add(new ModemParameter(key, name, group, section[0], choices, setting.allowed(), section[1], null));
    }

    private static void fixed(String group, String key, String name, String why) {
        ALL.add(new ModemParameter(key, name, group, "", List.of(), "", "", why));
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
        // Not in the editor, because PactorRATT leaves it alone. A backup has it.
        return key.equals(Setting.CALLSIGN) ? "Callsign for packet" : known == null ? "" : known.name();
    }

    /** Whether the user can change it. The TNC confirms a change in Host Mode, so it then counts at once. */
    static boolean changeable(String key) {
        ModemParameter known = known(key);
        return known != null && known.fixed() == null;
    }

    // ---- what the user wants

    /** Why a line of the init file can't be used, or null when it can. */
    static String initProblem(String key, String value) {
        ModemParameter known = known(key);
        return known == null ? "PactorRATT has no setting with that name."
                : known.fixed() != null ? known.fixed() : Setting.named(key).wrong(value);
    }

    @Override
    public String problem(ModemParameter parameter, String value) {
        if (parameter.fixed() != null) {
            return parameter.fixed();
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
        // Radio port 2 has its own of some.
        return Setting.first(lastSeen().get(parameter.key()));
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
        return USUAL.get(parameter.key());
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
