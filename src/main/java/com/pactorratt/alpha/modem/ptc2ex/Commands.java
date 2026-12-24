package com.pactorratt.alpha.modem.ptc2ex;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Checks a command the user wrote before it goes to the modem. Hostmode has commands of its own, and takes one
 * from the main menu when there is a {@code #} in front.
 */
final class Commands {

    /**
     * Hostmode's own commands. It goes by the first letters, so without the {@code #} a main menu command would be
     * taken for one of these: {@code PSKA} for {@code PS}, {@code MYLEVEL} for {@code M}.
     */
    private static final Pattern OWN = Pattern.compile("[%@][A-Z].*|(?:[A-IK-Z]|P[ST])(?:[ \\d].*)?");

    /** Receives a fax, and then nothing of Pactor works (manual, 10.4.22). {@code @F0} ends that. */
    private static final Pattern START_FAX = Pattern.compile("@F\\s*[1-9].*");

    /**
     * Main menu commands that would take the modem away from Pactor or from this program, or erase it: the least
     * that has to be typed, and the whole name.
     */
    private static final List<String[]> NOT_ALLOWED = List.of(
            // Other menus and other modes.
            new String[] {"PAC", "PACKET"}, new String[] {"FAX", "FAX"}, new String[] {"AU", "AUDIO"},
            new String[] {"SYS", "SYSTEST"}, new String[] {"A", "AMTOR"}, new String[] {"BAU", "BAUDOT"},
            new String[] {"PSKT", "PSKTERM"}, new String[] {"CWT", "CWTERM"}, new String[] {"MON", "MONITOR"},
            new String[] {"FE", "FEC"},
            // The connection itself.
            new String[] {"J", "JHOST"}, new String[] {"SERB", "SERBAUD"}, new String[] {"OFF", "OFF"},
            // Restarting, erasing and loading. The last two wait for something that never comes in Hostmode.
            new String[] {"RESE", "RESET"}, new String[] {"REST", "RESTART"}, new String[] {"BOOT", "BOOT"},
            new String[] {"UPDATE", "UPDATE"}, new String[] {"RELO", "RELOAD"}, new String[] {"VERI", "VERIFY"},
            new String[] {"BAK", "BAKUP"});

    /** Hostmode's own commands that only do something, or only ask. The callsign for a call isn't a setting. */
    private static final Pattern NO_SETTING =
            Pattern.compile("%[CIOQTV].*|@B|P[ST]|[CDGLV](?:[ \\d].*)?|#\\s*(?:DD?|U)\\b.*");

    private Commands() {
    }

    /** Then the settings have to be looked at afterwards. */
    static boolean mayChangeASetting(String command) {
        return !NO_SETTING.matcher(command.strip().toUpperCase(Locale.ROOT)).matches();
    }

    /** @return why it can't be sent, for the user, or null when it can */
    static String refusal(String command) {
        String typed = command.strip().toUpperCase(Locale.ROOT);
        if (typed.isEmpty()) {
            return "There is no command.";
        }
        if (typed.length() > CrcPacket.MAX_DATA || !typed.chars().allMatch(c -> c >= 0x20 && c < 0x7F)) {
            return "The PTC-IIex can't take that command.";
        }
        String name = typed.replaceFirst("^#\\s*", "").split("[\\s\\d]", 2)[0];
        if (name.equals("JHOST")) {
            return "PactorRATT stays in Hostmode until you disconnect.";
        }
        if (name.equals("PR") || START_FAX.matcher(typed).matches()) {
            return typed + " is not allowed: PactorRATT needs the modem in Pactor.";
        }
        if (!typed.startsWith("#")) {
            return typed.startsWith("@K") ? "KISS mode would end the connection."
                    : typed.matches("G\\s*\\d?") ? "PactorRATT reads the modem's news itself."
                    : OWN.matcher(typed).matches() ? null
                    : "Put # in front of a command from the PTC-IIex's main menu, such as #" + name + ".";
        }
        for (String[] known : NOT_ALLOWED) {
            if (known[1].startsWith(name) && name.length() >= known[0].length()) {
                return "#" + name + " is not allowed: PactorRATT needs the modem in Pactor, with its settings.";
            }
        }
        return null;
    }
}
