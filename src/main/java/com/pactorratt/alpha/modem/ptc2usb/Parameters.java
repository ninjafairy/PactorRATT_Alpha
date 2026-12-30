package com.pactorratt.alpha.modem.ptc2usb;

import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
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
import java.util.Set;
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

    /**
     * Of {@link ModemSettings#TIMEOUT}. 255 would switch the limit off, so that a call nobody answers never ends. The
     * program stops waiting for it after a while, and then shows no Cancel any more.
     */
    private static final int MOST_TRIES = 254;
    private static final String NO_LIMIT = "255";

    /** Two numbers, so it doesn't fit {@link Limits}. */
    private static final String CW_ID = "CWID";
    private static final Pattern CW_ID_VALUE = Pattern.compile("[0-5] [0-3]");

    /**
     * PactorRATT has always set these itself, so it isn't known yet that nothing breaks with another value. They stay locked
     * until that was tried on a real PTC-II and PTC-IIe ({@code docs/Settings_Locks_Plan.md}). One that has passed comes out of here.
     */
    private static final Set<String> NOT_TRIED =
            Set.of("CMSG", ModemSettings.CONNECT_TEXT, "BOX", "REMOTE", "HCR", "PDUPLEX", "PDTIMER");
    private static final String NOT_TRIED_YET = "Nobody has tried another value on a real modem yet. What can go wrong: ";

    /** What {@code CTEXT} can be: its {@code #} is a new line. */
    private static final Pattern TEXT_VALUE = Pattern.compile("(?=.*[^# ])[ -~]{1,249}");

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
        number(manual, group, "MAXERR", "Tries before giving up", 30, MOST_TRIES);
        choice(manual, group, "CYCLE", "Pactor-II cycle", "Always short", "Always long", "By itself");
        number(manual, group, "MAXUP", "Good packets before faster", 2, 30);
        number(manual, group, "MAXDOWN", "Bad packets before slower", 2, 30);
        number(manual, group, "MAXTRY", "Tries at a faster speed", 1, 9);
        number(manual, group, "MAXSUM", "Memory ARQ limit", 5, 60);
        choice(manual, group, "HCR", "Changeover at an empty line", "Off", "On");
        risky("Every empty line you send hands the link over.");
        choice(manual, group, "PDUPLEX", "Changeover by itself (Pactor duplex)", "Off", "On");
        risky("The modem hands the link over by itself, each time it has nothing left to send. You then get it back from the "
                + "other station, or with Seize.");
        number(manual, group, "PDTIMER", "Seconds until it takes the link itself", 2, 30);
        risky("It only counts with PDUPLEX 1. After this time the modem takes the link back by itself, if it has something "
                + "to send. PactorRATT keeps your text until you have the link, so that is rare.");
        group = "Mailbox and connect text";
        choice(manual, group, "CMSG", "Send the modem's own connect text", "Off", "On");
        risky("When someone calls you, the modem takes the link and sends its connect text first. PactorRATT doesn't "
                + "show it.");
        text(manual, group, ModemSettings.CONNECT_TEXT, "The modem's connect text");
        risky("It is only sent with CMSG 1. The modem takes the link for it, and PactorRATT doesn't show it.");
        choice(manual, group, "REMOTE", "Commands from the other station", "Off", "On", "On, the radio too");
        risky("The station you are linked with can use your modem. It can read the mailbox and leave messages, clear "
                + "text you haven't sent yet, and change CSDELAY. It can also restart the modem: then the link ends, "
                + "and you have to connect PactorRATT again. With 2 it can tune your radio too.");
        choice(manual, group, "BOX", "Mailbox without //", "Off", "On", "Off, only personal messages",
                "On, only personal messages");
        risky("With 1 or 3 the station you are linked with needs no // in front of a command, and REMOTE 0 doesn't "
                + "stop it any more. What it can do is said at REMOTE.");
        group = "Signal";
        number(manual, group, "APOWER", "Automatic power (0 is off)", 0, 200);
        choice(manual, group, "EQUALIZE", "Pactor-III equalizing", "Off", "Slight", "Moderate");
        // Pactor-III needs one of the last three.
        choice(manual, group, "TONES", "Tones", "Low, 1200/1400 Hz", "High, 2300/2100 Hz", "MARK and SPACE",
                "Pactor-III, 1200/1400 Hz", "Pactor-III, 1400/1600 Hz", "Pactor-III, 1600/1800 Hz");
        risky("Below 3, no link goes to Pactor-III. With anything but 4 you are on another audio frequency than most "
                + "SCS stations, and they may not hear you.");
        String tone = "It only counts with TONES 2. MARK and SPACE have to be 200 Hz apart, or nobody can link with "
                + "you.";
        number(manual, group, "MARK", "Mark tone (Hz)", 300, 2700);
        risky(tone);
        number(manual, group, "SPACE", "Space tone (Hz)", 300, 2700);
        risky(tone);
        choice(manual, group, "AQRG", "Follow the other's frequency", "Off", "On");
        number(manual, group, "PHASE", "Clock correction (ppm)", -120, 120);
        risky("With a wrong correction, links fail or break.");
        group = "Text";
        choice(manual, group, "MODE", "Compression", "None", "Huffman", "All of Pactor-II's");
        choice(manual, group, "RLE", "Run length coding", "Off", "On");
        choice(manual, group, "UMLAUTS", "German umlauts in Huffman", "Off", "On");
        group = "CW ID";
        ALL.add(new ModemParameter(CW_ID, "CW ID: when, and how", group, "1 0", List.of(),
                "Two numbers: 0 to 5, a space, 0 to 3", manualText(manual, CW_ID), Access.FREE, null));
        number(manual, group, "CWSPEED", "CW speed (letters a minute)", 40, 1200);
        number(manual, group, "CWWEIGHT", "CW weight (%)", 5, 95);
        group = "Sound and display";
        choice(manual, group, "CHOBELL", "Beep at a changeover", "Off", "On");
        choice(manual, group, "BELL", "Others can ring the bell", "Off", "On");
        choice(manual, group, "CWMONI", "CW side tone", "Off", "When sending", "When sending and receiving");
        number(manual, group, "BRIGHTN", "Display brightness", 1, 7);

        group = "Locked, or set in another window";
        shown(manual, group, "MYCALL", "Callsign");
        elsewhere("It is Pactor Callsign under Settings → Program.");
        shown(manual, group, "MYLEVEL", "Highest Pactor level");
        elsewhere("Set the highest Pactor level under Settings → Modem.");
        choice(manual, group, "LISTEN", "Listen", "Off", "On");
        elsewhere("Listen is on when the FEC window is.");
        choice(manual, group, "LOCK", "Lock settings", "Off", "On");
        locked("At 1 the modem takes no changes and doesn't say so, and PactorRATT has to make some.");
        choice(manual, group, "ARX", "Answer AMTOR calls", "Off", "On");
        locked("At 1, a call in AMTOR takes the modem out of Pactor.");
        choice(manual, group, "TNC", "TNC emulation", "Off", "With Ctrl-A echo", "With the * prompt");
        locked("At 2 the modem has another prompt, and PactorRATT can't connect.");
        shown(manual, group, "SERBAUD", "Serial port speed");
        locked("With another speed than the COM port's, the next connect fails.");
        shown(manual, group, "PTCHN", "Hostmode channel");
        locked("It makes no difference. PactorRATT finds the channel by itself.");
        shown(manual, group, "TERM", "Terminal mode");
        locked("It makes no difference. It is only about the modem's prompt, and PactorRATT knows them all.");
        shown(manual, group, "STATUS", "Status messages");
        locked("It makes no difference to you. At 2 the modem says when its status has changed, so PactorRATT "
                + "needn't ask all the time.");
        shown(manual, group, "ESCCHR", "Escape character");
        locked("It makes no difference. PactorRATT doesn't use it.");
    }

    /**
     * What PactorRATT sets unless the user has chosen something else, by name. {@code TONES} is 0 on a new PTC, and no link
     * goes to Pactor-III with that. SCS recommends 4: Pactor-III tones, centered on 1500 Hz. The reasons for the others
     * are at {@link Setting} and above.
     */
    private static final Map<String, String> USUAL = Map.of("TONES", "4", "ARX", "0", "LOCK", "0", "STATUS", "2", "CMSG", "0",
            "BOX", "0", "REMOTE", "0", "HCR", "0", "PDUPLEX", "0");

    private final Path configDir;
    private final OptionValues options;
    private final InitFile init;
    private final boolean forATry;

    /** @param forATry also those in {@link #NOT_TRIED} can be changed */
    Parameters(Path configDir, OptionValues options, boolean forATry) {
        this.configDir = configDir;
        this.options = options;
        this.forATry = forATry;
        init = new InitFile(configDir, forATry);
    }

    // ---- what there is

    private static void number(Map<String, String[]> manual, String group, String key, String name, int least,
                               int most) {
        LIMITS.put(key, new Limits(least, most));
        ALL.add(new ModemParameter(key, name, group, factory(manual, key), List.of(), least + " to " + most,
                manualText(manual, key), Access.FREE, null));
    }

    /** @param means what 0, 1 and so on mean */
    private static void choice(Map<String, String[]> manual, String group, String key, String name, String... means) {
        LIMITS.put(key, new Limits(0, means.length - 1));
        List<Choice> choices = new ArrayList<>();
        for (int i = 0; i < means.length; i++) {
            choices.add(new Choice(String.valueOf(i), means[i]));
        }
        ALL.add(new ModemParameter(key, name, group, factory(manual, key), choices, "0 to " + (means.length - 1),
                manualText(manual, key), Access.FREE, null));
    }

    private static void text(Map<String, String[]> manual, String group, String key, String name) {
        ALL.add(new ModemParameter(key, name, group, factory(manual, key), List.of(),
                "Up to 249 plain characters. # starts a new line", manualText(manual, key), Access.FREE, null));
    }

    /** One that nobody types or picks here. */
    private static void shown(Map<String, String[]> manual, String group, String key, String name) {
        ALL.add(new ModemParameter(key, name, group, factory(manual, key), List.of(), "", manualText(manual, key), Access.FREE,
                null));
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
        return ALL.stream().map(parameter -> asItIs(parameter, forATry)).toList();
    }

    private static ModemParameter asItIs(ModemParameter parameter, boolean forATry) {
        return forATry || !NOT_TRIED.contains(parameter.key()) ? parameter
                : parameter.with(Access.LOCKED, NOT_TRIED_YET + parameter.why());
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
        return SHOWN_IN_HOSTMODE && known != null && known.changeable();
    }

    // ---- what the user wants

    /** Why a line of the init file can't be used, or null when it can. */
    static String initProblem(String key, String value, boolean forATry) {
        ModemParameter known = named(key);
        if (known == null) {
            return "PactorRATT has no setting with that name.";
        }
        ModemParameter now = asItIs(known, forATry);
        return !now.changeable() ? now.why()
                : LEVELS.containsKey(key) ? "the audio levels are set under Settings → Modem."
                : wrong(key, value);
    }

    /** The way the modem shows it, so that the two can be compared: without a plus or zeros in front. */
    static String tidy(String key, String value) {
        // Not every terminal mode shows a new line at the end of the text.
        return key.equals(ModemSettings.CONNECT_TEXT) ? value.replaceFirst("[# ]+$", "")
                : key.equals(CW_ID) ? value : String.valueOf(Integer.parseInt(value));
    }

    private static String wrong(String key, String value) {
        if (key.equals(ModemSettings.CONNECT_TEXT)) {
            return TEXT_VALUE.matcher(value).matches() ? null : "must be 1 to 249 characters, without accents and the like.";
        }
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
        if (!parameter.changeable()) {
            return parameter.why();
        }
        String wrong = wrong(parameter.key(), value);
        return wrong == null ? null : parameter.key() + " " + wrong;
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
        String key = parameter.key();
        return usual(key, key.equals(ModemSettings.TIMEOUT) && NO_LIMIT.equals(modems(parameter)) ? NO_LIMIT : null);
    }

    /** @return {@code own} when PactorRATT leaves this one to the modem */
    static String usual(String key, String own) {
        return key.equals(ModemSettings.TIMEOUT) && NO_LIMIT.equals(own) ? String.valueOf(MOST_TRIES)
                : USUAL.getOrDefault(key, own);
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
