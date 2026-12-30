package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.radio.Callsign;

import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;

/**
 * The user's two callsigns. The modem keeps what it has for one that is empty.
 *
 * @param callsign for anything but Pactor. Only for a modem with a {@link ModemType#callsignUse}.
 * @param pactor   for Pactor, and so the one the rest of the program goes by
 */
public record OwnCalls(String callsign, String pactor) {

    public OwnCalls {
        callsign = tidy(callsign);
        pactor = tidy(pactor);
    }

    public static OwnCalls onlyPactor(String callsign) {
        return new OwnCalls("", callsign);
    }

    private static String tidy(String typed) {
        return typed == null ? "" : typed.strip().toUpperCase(Locale.ROOT);
    }

    /**
     * Why the user can't have these, in words for the user, or null when all is well.
     *
     * @param modems the user's, or all while none has been set up. Then one that takes them is enough.
     */
    public String problem(List<ModemType> modems) {
        String problem = pactorProblem(modems);
        return problem == null ? callsignProblem(modems) : problem;
    }

    /** {@link #problem} of {@link #callsign} alone. It can stay empty, because nothing in Pactor needs it. */
    public String callsignProblem(List<ModemType> modems) {
        return callsign.isEmpty() ? null : problem("Callsign", callsign,
                modems.stream().filter(modem -> modem.callsignUse() != null).toList(), ModemType::callsignProblem,
                "It is one callsign of up to 6 letters and digits, with or without an SSID, such as N0CALL or N0CALL-7.\n"
                        + "What else belongs to it, as in N0CALL/P, only goes into Pactor Callsign.\n"
                        + "If yours is longer, leave Callsign empty. Pactor doesn't need it.");
    }

    /** {@link #problem} of {@link #pactor} alone. */
    public String pactorProblem(List<ModemType> modems) {
        if (pactor.isEmpty()) {
            return "Enter your callsign, such as N0CALL.";
        }
        if (Callsign.bare(pactor).isEmpty()) {
            return "There is no callsign in " + pactor + ".\nIt needs a letter and a digit, such as N0CALL.";
        }
        String once = Callsign.withoutPacketParts(pactor);
        if (pactor.contains("/") && !once.contains("/")) {
            return pactor + " is the same callsign twice. In Pactor it is only " + once + ".";
        }
        return problem("Pactor Callsign", pactor, modems, ModemType::pactorCallsignProblem,
                "It has room for 8 characters, such as N0CALL or N0CALL/P.");
    }

    /** @param anyModems what to say when none of several takes it */
    private static String problem(String field, String call, List<ModemType> modems,
                                  BiFunction<ModemType, String, String> rule, String anyModems) {
        List<String> problems = modems.stream().map(modem -> rule.apply(modem, call)).toList();
        if (problems.isEmpty() || problems.contains(null)) {
            return null;
        }
        return call + " can't be your " + field + ".\n" + (problems.size() == 1 ? problems.getFirst() : anyModems);
    }
}
