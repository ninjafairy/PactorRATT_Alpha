package com.pactorratt.alpha.modem.dxp38;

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
        add(manual, group, Setting.FILTER, "Receive filter", new Choice("0", "55 Hz"), new Choice("1", "75 Hz"),
                new Choice("2", "100 Hz"));
        add(manual, group, Setting.NORMAL_TONES, "Normal tones");
        add(manual, group, Setting.FSK_OUTPUT, "Normal FSK output");

        String needed = "PactorRATT handles this itself, so it sets it at each connect.";
        group = "Set by PactorRATT";
        fixed(group, "MYCALL", "Callsign", "Set your callsign under Settings → Program.");
        fixed(group, "FEC RATE", "FEC speed", "Pick it in the FEC window.");
        fixed(group, "FEC REPEAT", "FEC repeats", "Pick it in the FEC window.");
        fixed(group, "ECHO", "Copy of what is sent", needed);
        fixed(group, "+? OVER", "+? hands the link over", needed);
        fixed(group, "WRU", "Answer \"Who are you?\" in AMTOR", needed);
        fixed(group, "CROSS CODE", "Answer AMTOR calls", needed);
        fixed(group, "CONNECT", "Answer calls", needed);
    }

    private final InitFile init;

    Parameters(Path configDir) {
        init = new InitFile(configDir);
    }

    private static void add(Map<String, String> manual, String group, Setting setting, String name, Choice... choices) {
        ALL.add(new ModemParameter(setting.key, name, group, setting.standard,
                setting.isSwitch() ? ON_OFF : List.of(choices), setting.allowed(), manual.get(setting.key), null));
    }

    private static void fixed(String group, String key, String name, String why) {
        ALL.add(new ModemParameter(key, name, group, "", List.of(), "", "", why));
    }

    private static Map<String, String> manual() {
        try (InputStream in = Parameters.class.getResourceAsStream(MANUAL)) {
            Map<String, String> sections = new HashMap<>();
            for (String section : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n")
                    .split("(?m)^== ")) {
                String[] part = section.split("\n", 2);
                if (part.length == 2 && Setting.named(part[0]) != null) {
                    sections.put(part[0], part[1].strip() + "\n\n(HAL E2005 Rev. D, section "
                            + (Setting.named(part[0]).isSwitch() ? "3.3)" : "3.4)"));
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
        return ALL.stream().filter(parameter -> parameter.key().equals(key)).map(ModemParameter::fixed).findFirst()
                .orElse("PactorRATT has no setting with that name.");
    }

    @Override
    public String problem(ModemParameter parameter, String value) {
        if (parameter.fixed() != null) {
            return parameter.fixed();
        }
        String wrong = Setting.named(parameter.key()).wrong(value);
        return wrong == null ? null : parameter.key() + " " + wrong;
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
