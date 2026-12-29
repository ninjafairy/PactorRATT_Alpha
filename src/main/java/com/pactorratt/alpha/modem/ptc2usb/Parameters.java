package com.pactorratt.alpha.modem.ptc2usb;

import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Choice;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.OptionValues;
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
import java.util.regex.Pattern;

/**
 * The PTC-IIusb's settings for the settings editor: those that matter for Pactor, with the manual's text. What the user
 * wants instead of the modem's own goes to {@link InitFile}. Only the audio levels don't: they are options of the
 * modem, so that they can be set in both places.
 */
final class Parameters implements ModemParameters {

    /**
     * One that can be changed.
     *
     * @param least of a number, or of the first of two
     * @param most  the same
     */
    private record Limits(int least, int most) {
    }

    private static final String MANUAL = "manual.txt";
    private static final String MANUAL_NAME = "SCS PTC-IIusb manual 4.0, section ";

    /**
     * True once a real PTC-IIusb has shown that it changes its settings in Hostmode. A PTC-II and a PTC-IIe did, all of
     * them ({@code ptc2_probe.py changes}, 2026-12-23, firmware 4.1r). They showed the new values at their prompt
     * afterwards. The log of a real one has that too, for what was changed there: see {@code putBack} in the driver.
     */
    private static final boolean SHOWN_IN_HOSTMODE = false;

    /** Two numbers, so it doesn't fit {@link Limits}. */
    private static final String CW_ID = "CWID";
    private static final Pattern CW_ID_VALUE = Pattern.compile("[0-5] [0-3]");

    /** Kept as options of the modem, not in the init file. */
    private static final Map<String, ModemOption<Integer>> LEVELS =
            Map.of("PSKAMPL", Ptc2usbModem.PSK_LEVEL, "FSKAMPL", Ptc2usbModem.FSK_LEVEL);

    private static final Map<String, Limits> LIMITS = new HashMap<>();
    private static final List<ModemParameter> ALL = new ArrayList<>();

    static {
        Map<String, String[]> manual = manual();
        String group = "Audio level";
        number(manual, group, "PSKAMPL", "PSK audio level (mV)", 30, 3000);
        number(manual, group, "FSKAMPL", "FSK audio level (mV)", 30, 3000);
        group = "Timing";
        number(manual, group, "TXDELAY", "Transmit delay (x 5 ms)", 1, 31);
        number(manual, group, "CSDELAY", "Response delay (x 5 ms)", 1, 31);
        group = "Link";
        choice(manual, group, "CONTYPE", "Calls to accept", "None", "Normal only", "Robust only", "All");
        number(manual, group, "MAXERR", "Tries before giving up", 30, 255);
        choice(manual, group, "CYCLE", "Pactor-II cycle", "Always short", "Always long", "By itself");
        number(manual, group, "MAXUP", "Good packets before faster", 2, 30);
        number(manual, group, "MAXDOWN", "Bad packets before slower", 2, 30);
        number(manual, group, "MAXTRY", "Tries at a faster speed", 1, 9);
        number(manual, group, "MAXSUM", "Memory ARQ limit", 5, 60);
        group = "Signal";
        number(manual, group, "APOWER", "Automatic power (0 is off)", 0, 200);
        choice(manual, group, "EQUALIZE", "Pactor-III equalizing", "Off", "Slight", "Moderate");
        // Pactor-III needs one of the last three.
        choice(manual, group, "TONES", "Tones", "Low, 1200/1400 Hz", "High, 2300/2100 Hz", "MARK and SPACE",
                "Pactor-III, 1200/1400 Hz", "Pactor-III, 1400/1600 Hz", "Pactor-III, 1600/1800 Hz");
        number(manual, group, "MARK", "Mark tone (Hz)", 300, 2700);
        number(manual, group, "SPACE", "Space tone (Hz)", 300, 2700);
        choice(manual, group, "AQRG", "Follow the other's frequency", "Off", "On");
        number(manual, group, "PHASE", "Clock correction (ppm)", -120, 120);
        group = "Text";
        choice(manual, group, "MODE", "Compression", "None", "Huffman", "All of Pactor-II's");
        choice(manual, group, "RLE", "Run length coding", "Off", "On");
        choice(manual, group, "UMLAUTS", "German umlauts in Huffman", "Off", "On");
        group = "CW ID";
        ALL.add(new ModemParameter(CW_ID, "CW ID: when, and how", group, "1 0", List.of(),
                "Two numbers: 0 to 5, a space, 0 to 3", manualText(manual, CW_ID), null));
        number(manual, group, "CWSPEED", "CW speed (letters a minute)", 40, 1200);
        number(manual, group, "CWWEIGHT", "CW weight (%)", 5, 95);
        group = "Sound and display";
        choice(manual, group, "CHOBELL", "Beep at a changeover", "Off", "On");
        choice(manual, group, "BELL", "Others can ring the bell", "Off", "On");
        choice(manual, group, "CWMONI", "CW side tone", "Off", "When sending", "When sending and receiving");
        number(manual, group, "BRIGHTN", "Display brightness", 1, 7);

        group = "Set by PactorRATT";
        String needed = "PactorRATT needs this one as it sets it. The modem gets its own back at disconnect.";
        String talk = "PactorRATT and the PTC-IIusb need this one to talk to each other.";
        fixed(group, "MYCALL", "Callsign", "Set your callsign under Settings → Program.");
        fixed(group, "MYLEVEL", "Highest Pactor level", "Set the highest Pactor level under Settings → Modem.");
        fixed(group, "LISTEN", "Listen", "Listen is on when the FEC window is.");
        fixed(group, "CMSG", "The modem's own connect text", needed);
        fixed(group, "BOX", "Mailbox without //", needed);
        fixed(group, "REMOTE", "Commands from other stations", needed);
        fixed(group, "LOCK", "Lock settings", needed);
        fixed(group, "HCR", "Changeover at an empty line", needed);
        fixed(group, "PDUPLEX", "Pactor duplex", needed);
        fixed(group, "PTCHN", "Hostmode channel", talk);
        fixed(group, "STATUS", "Status messages", needed);
        fixed(group, "TERM", "Terminal mode", talk);
        fixed(group, "TNC", "TNC emulation", talk);
        fixed(group, "ESCCHR", "Escape character", talk);
        fixed(group, "SERBAUD", "Serial port speed", talk);
    }

    /**
     * What PactorRATT sets unless the user has chosen something else, by name. {@code TONES} is 0 on a new PTC, and no link
     * goes to Pactor-III with that. SCS recommends 4: Pactor-III tones, centered on 1500 Hz.
     */
    private static final Map<String, String> USUAL = Map.of("TONES", "4");

    private final Path configDir;
    private final OptionValues options;
    private final InitFile init;

    Parameters(Path configDir, OptionValues options) {
        this.configDir = configDir;
        this.options = options;
        init = new InitFile(configDir);
    }

    // ---- what there is

    private static void number(Map<String, String[]> manual, String group, String key, String name, int least,
                               int most) {
        LIMITS.put(key, new Limits(least, most));
        ALL.add(new ModemParameter(key, name, group, factory(manual, key), List.of(), least + " to " + most,
                manualText(manual, key), null));
    }

    /** @param means what 0, 1 and so on mean */
    private static void choice(Map<String, String[]> manual, String group, String key, String name, String... means) {
        LIMITS.put(key, new Limits(0, means.length - 1));
        List<Choice> choices = new ArrayList<>();
        for (int i = 0; i < means.length; i++) {
            choices.add(new Choice(String.valueOf(i), means[i]));
        }
        ALL.add(new ModemParameter(key, name, group, factory(manual, key), choices, "0 to " + (means.length - 1),
                manualText(manual, key), null));
    }

    private static void fixed(String group, String key, String name, String why) {
        ALL.add(new ModemParameter(key, name, group, "", List.of(), "", "", why));
    }

    /** By name: the section's number and its text. */
    private static Map<String, String[]> manual() {
        try (InputStream in = Parameters.class.getResourceAsStream(MANUAL)) {
            Map<String, String[]> sections = new HashMap<>();
            for (String section : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n")
                    .split("(?m)^== ")) {
                String[] part = section.split("\n", 2);
                String[] head = part[0].split(" ");
                if (part.length == 2 && head.length == 2) {
                    sections.put(head[0], new String[] {head[1], part[1].strip()});
                }
            }
            return sections;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String manualText(Map<String, String[]> manual, String key) {
        String[] section = manual.get(key);
        return section[1] + "\n\n(" + MANUAL_NAME + section[0] + ")";
    }

    private static String factory(Map<String, String[]> manual, String key) {
        return manual.get(key)[1].lines().findFirst().orElse("").replaceFirst("^Default setting: *", "");
    }

    @Override
    public List<ModemParameter> all() {
        return List.copyOf(ALL);
    }

    private static ModemParameter named(String key) {
        return ALL.stream().filter(parameter -> parameter.key().equals(key)).findFirst().orElse(null);
    }

    /** What the user sees for any of the modem's settings, in the editor or not. */
    static String name(String key) {
        ModemParameter known = named(key);
        return known == null ? "" : known.name();
    }

    /**
     * Whether the user can change it on a connected modem. In Hostmode the modem only ever says OK, so that needs
     * proof: see {@link #SHOWN_IN_HOSTMODE}. Until then a change counts from the next connect, where it is checked.
     */
    static boolean atOnce(String key) {
        ModemParameter known = named(key);
        return SHOWN_IN_HOSTMODE && known != null && known.fixed() == null;
    }

    // ---- what the user wants

    /** Why a line of the init file can't be used, or null when it can. */
    static String initProblem(String key, String value) {
        ModemParameter known = named(key);
        if (known == null) {
            return "PactorRATT has no setting with that name.";
        }
        return known.fixed() != null ? known.fixed()
                : LEVELS.containsKey(key) ? "the audio levels are set under Settings → Modem."
                : wrong(key, value);
    }

    /** The way the modem shows it, so that the two can be compared: without a plus or zeros in front. */
    static String tidy(String key, String value) {
        return key.equals(CW_ID) ? value : String.valueOf(Integer.parseInt(value));
    }

    private static String wrong(String key, String value) {
        if (key.equals(CW_ID)) {
            return CW_ID_VALUE.matcher(value).matches() ? null : "must be two numbers: 0 to 5, a space, 0 to 3.";
        }
        Limits limits = LIMITS.get(key);
        try {
            int number = Integer.parseInt(value);
            if (number >= limits.least() && number <= limits.most()) {
                return null;
            }
        } catch (NumberFormatException e) {
            // Said below.
        }
        return "must be " + limits.least() + " to " + limits.most() + ".";
    }

    @Override
    public String problem(ModemParameter parameter, String value) {
        String problem = parameter.fixed() != null ? parameter.fixed() : wrong(parameter.key(), value);
        return problem == null ? null : parameter.fixed() != null ? problem : parameter.key() + " " + problem;
    }

    @Override
    public String modems(ModemParameter parameter) {
        try {
            List<SettingsBackup> backups = backups();
            return backups.isEmpty() ? null : backups.getFirst().values().get(parameter.key());
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public String chosen(ModemParameter parameter) {
        ModemOption<Integer> level = LEVELS.get(parameter.key());
        if (level != null) {
            Integer set = options.get(level);
            return set == null ? null : set.toString();
        }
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

    /** @return {@code own} when PactorRATT leaves this one to the modem */
    static String usual(String key, String own) {
        return USUAL.getOrDefault(key, own);
    }

    @Override
    public void choose(ModemParameter parameter, String value) throws IOException {
        String problem = value == null ? null : problem(parameter, value);
        if (problem != null) {
            throw new IOException(problem);
        }
        ModemOption<Integer> level = LEVELS.get(parameter.key());
        if (level != null) {
            options.set(level, value == null ? null : Integer.valueOf(value));
        } else {
            init.set(parameter.key(), value == null ? null : tidy(parameter.key(), value));
        }
    }

    @Override
    public List<SettingsBackup> backups() throws IOException {
        return new Backups(configDir, ModemFolder.NAME).all();
    }
}
