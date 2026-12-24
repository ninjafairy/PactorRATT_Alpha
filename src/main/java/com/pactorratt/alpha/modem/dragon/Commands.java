package com.pactorratt.alpha.modem.dragon;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Checks a command the user wrote before it goes to the modem. Hostmode has commands of its own, and takes one
 * from the main menu when there is a {@code #} in front. The manual doesn't mention the {@code #}: it is known from
 * the PTC-II and PTC-IIe, and from what other programs send to a P4dragon.
 */
final class Commands {

    /**
     * Hostmode's own commands. It goes by the first letters, so without the {@code #} a main menu command would be
     * taken for one of these: {@code PSKA} for {@code PS}, {@code MYLEVEL} for {@code M}.
     */
    private static final Pattern OWN = Pattern.compile("[%@][A-Z].*|(?:[A-IK-Z]|PS)(?:[ \\d].*)?");

    /** Starts receiving FAX, and then the modem takes no Pactor calls (manual, Hostmode, @F). */
    private static final Pattern FAX = Pattern.compile("@F *[1-9].*");

    /**
     * Main menu commands that would take the modem away from Pactor or from this program, erase it, or keep this
     * program's settings for good: the least that has to be typed, and the whole name. Most are in the manual. The
     * others are only in the list that a DR-7800 shows for {@code Help}.
     */
    private static final List<String[]> NOT_ALLOWED = List.of(
            // Other menus and other modes.
            new String[] {"PAC", "PACKET"}, new String[] {"FAX", "FAX"}, new String[] {"AU", "AUDIO"},
            new String[] {"TRX", "TRX"}, new String[] {"RCU", "RCU"}, new String[] {"SYS", "SYSTEST"},
            new String[] {"BT", "BT"},
            new String[] {"A", "AMTOR"}, new String[] {"BAU", "BAUDOT"}, new String[] {"PSKT", "PSKTERM"},
            new String[] {"CWT", "CWTERM"}, new String[] {"MON", "MONITOR"}, new String[] {"FE", "FEC"},
            // While the PACTOR monitor runs, the modem takes no calls and can't make any.
            new String[] {"PMON", "PMONITOR"},
            // The connection itself.
            new String[] {"J", "JHOST"}, new String[] {"SERB", "SERBAUD"}, new String[] {"KISS", "KISS"},
            new String[] {"HAYON", "HAYON"}, new String[] {"AT", "AT"},
            // Switching off, restarting, erasing and loading.
            new String[] {"OFF", "OFF"}, new String[] {"RESE", "RESET"}, new String[] {"REST", "RESTART"},
            new String[] {"RELO", "RELOAD"}, new String[] {"BAK", "BAKUP"}, new String[] {"BOOT", "BOOT"},
            new String[] {"UPDATE", "UPDATE"},
            // All settings at once: SAP would keep this program's as the modem's own, and LAP would undo them.
            new String[] {"SAP", "SAP"}, new String[] {"LAP", "LAP"});

    /** Hostmode's own commands that only do something, or only ask. The callsign for a call isn't a setting. */
    private static final Pattern NO_SETTING =
            Pattern.compile("%[CIOQTV].*|@B|[CDGLV](?:[ \\d].*)?|#\\s*(?:DD?|U)\\b.*");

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
            return "The P4dragon can't take that command.";
        }
        String name = typed.replaceFirst("^#\\s*", "").split("[\\s\\d]", 2)[0];
        if (name.equals("JHOST")) {
            return "PactorRATT stays in Hostmode until you disconnect.";
        }
        if (typed.matches("#?\\s*@K.*")) {
            return "KISS mode would end the connection.";
        }
        if (!typed.startsWith("#")) {
            return FAX.matcher(typed).matches() ? "@F is not allowed: PactorRATT needs the modem in Pactor."
                    : typed.matches("G\\s*\\d?") ? "PactorRATT reads the modem's news itself."
                    : OWN.matcher(typed).matches() ? null
                    : "Put # in front of a command from the P4dragon's main menu, such as #" + name + ".";
        }
        for (String[] known : NOT_ALLOWED) {
            if (known[1].startsWith(name) && name.length() >= known[0].length()) {
                return "#" + name + " is not allowed: PactorRATT needs the modem in Pactor, with its settings.";
            }
        }
        return null;
    }
}
