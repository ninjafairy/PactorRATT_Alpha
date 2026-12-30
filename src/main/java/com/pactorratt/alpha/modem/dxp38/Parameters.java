package com.pactorratt.alpha.modem.dxp38;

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
 * The DXP38's settings for the settings editor: those that matter in P-MODE, with the text of HAL's document. What the
 * user wants goes to {@link InitFile}. The modem can't show what it has, and nothing of its own has to be put back.
 */
final class Parameters implements ModemParameters {

    private static final String MANUAL = "manual.txt";
    private static final List<Choice> ON_OFF = List.of(new Choice(Setting.ON, ""), new Choice(Setting.OFF, ""));
    private static final List<ModemParameter> ALL = new ArrayList<>();

    static {
        Map<String, String> manual = manual();
        String group = "Speed and errors";
        add(manual, group, Setting.SPEED, "Speed", new Choice("0", "100 baud"), new Choice("1", "200 baud"),
                new Choice("2", "By itself"));
        add(manual, group, Setting.MAX_UP, "Good packets before 200 baud");
        add(manual, group, Setting.MAX_DOWN, "Bad packets before 100 baud");
        add(manual, group, Setting.MAX_TRY, "Tries at 200 baud");
        add(manual, group, Setting.MAX_ERRORS, "Tries before giving up");
        add(manual, group, Setting.MEMORY_ARQ, "Memory ARQ limit");
        add(manual, group, Setting.HUFFMAN, "Compression");
        group = "Timing";
        add(manual, group, Setting.CS_DELAY, "Response delay (ms)");
        add(manual, group, Setting.CONTROL_DELAY, "Control delay (ms)");
        add(manual, group, Setting.TRANSMIT_DELAY, "Transmit delay (ms)");
        add(manual, group, Setting.AUDIO_DELAY, "Audio delay (ms)");
        group = "Signal";
        add(manual, group, Setting.TONES, "Mark and space tone (Hz)");
        risky("Other stations with Pactor-I are on 2100 and 2300 Hz, and may not hear you on others.");
        add(manual, group, Setting.FILTER, "Receive filter", new Choice("0", "55 Hz"), new Choice("1", "75 Hz"),
                new Choice("2", "100 Hz"));
        risky("HAL suggests 100 Hz for P-MODE. With a narrower one the modem may hear worse.");
        add(manual, group, Setting.NORMAL_TONES, "Normal tones");
        add(manual, group, Setting.FSK_OUTPUT, "Normal FSK output");
        group = "Calls and text";
        add(manual, group, Setting.CONNECT, "Answer calls");
        add(manual, group, Setting.OVER_IN_TEXT, "+? hands the link over");
        risky("Each +? in your text hands the link over. What follows it waits until you have the link again, and a few characters "
                + "of it can get lost.");

        group = "Locked, or set in another window";
        shown(manual, group, "MYCALL", "Callsign");
        elsewhere("It is Pactor Callsign under Settings → Program.");
        shown(manual, group, "FEC RATE", "FEC speed");
        elsewhere("Pick it in the FEC window.");
        shown(manual, group, "FEC REPEAT", "FEC repeats");
        elsewhere("Pick it in the FEC window.");
        shown(manual, group, "ECHO", "Copy of what is sent");
        locked("With ON your own text could show up as the other station's.");
        shown(manual, group, "CROSS CODE", "Answer AMTOR calls");
        locked("With any other value the modem answers calls in AMTOR too, and leaves P-MODE for that.");
        shown(manual, group, "WRU", "Answer \"Who are you?\"");
        locked("With ON the modem answers by itself, with whatever text it has. PactorRATT doesn't set that text.");
    }

    /** What PactorRATT sets that isn't what a DXP38 has when it is switched on, by name. The reasons are above. */
    private static final Map<String, String> USUAL = Map.of(Setting.OVER_IN_TEXT.key, Setting.OVER_IN_TEXT.standard,
            "ECHO", Setting.OFF, "CROSS CODE", "0", "WRU", Setting.OFF);

    private final InitFile init;

    Parameters(Path configDir) {
        init = new InitFile(configDir);
    }

    private static void add(Map<String, String> manual, String group, Setting setting, String name, Choice... choices) {
        // The one that PactorRATT sets to something else than the modem has.
        String standard = setting == Setting.OVER_IN_TEXT ? Setting.ON : setting.standard;
        ALL.add(new ModemParameter(setting.key, name, group, standard, setting.isSwitch() ? ON_OFF : List.of(choices),
                setting.allowed(), manual.get(setting.key), Access.FREE, null));
    }

    /** One that nobody types or picks here. */
    private static void shown(Map<String, String> manual, String group, String key, String name) {
        ALL.add(new ModemParameter(key, name, group, "", List.of(), "", manual.get(key), Access.FREE, null));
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

    private static Map<String, String> manual() {
        try (InputStream in = Parameters.class.getResourceAsStream(MANUAL)) {
            Map<String, String> sections = new HashMap<>();
            for (String section : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n")
                    .split("(?m)^== ")) {
                // The name, and the number of the section.
                String[] part = section.split("\n", 2);
                String[] head = part[0].split(" (?=[\\d.]+$)");
                if (part.length == 2 && head.length == 2) {
                    sections.put(head[0], part[1].strip() + "\n\n(HAL E2005 Rev. D, section " + head[1] + ")");
                }
            }
            return sections;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<ModemParameter> all() {
        return List.copyOf(ALL);
    }

    /** It has no command that does. */
    @Override
    public boolean modemShowsThem() {
        return false;
    }

    /** Why a line of the init file can't be used, or null when it can. */
    static String initProblem(String key, String value) {
        Setting setting = Setting.named(key);
        if (setting != null) {
            return setting.wrong(value);
        }
        return ALL.stream().filter(parameter -> parameter.key().equals(key)).map(ModemParameter::why).findFirst()
                .orElse("PactorRATT has no setting with that name.");
    }

    @Override
    public String problem(ModemParameter parameter, String value) {
        if (!parameter.changeable()) {
            return parameter.why();
        }
        String wrong = Setting.named(parameter.key()).wrong(value);
        return wrong == null ? null : parameter.key() + " " + wrong;
    }

    @Override
    public String usual(ModemParameter parameter) {
        return USUAL.get(parameter.key());
    }

    @Override
    public String modems(ModemParameter parameter) {
        return null;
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
    public void choose(ModemParameter parameter, String value) throws IOException {
        String problem = value == null ? null : problem(parameter, value);
        if (problem != null) {
            throw new IOException(problem);
        }
        init.set(parameter.key(), value == null ? null : Setting.tidy(value));
    }

    @Override
    public List<SettingsBackup> backups() {
        return List.of();
    }
}
