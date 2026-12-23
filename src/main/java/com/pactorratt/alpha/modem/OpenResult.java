package com.pactorratt.alpha.modem;

/**
 * How {@link ModemDriver#open} went.
 *
 * @param message  for {@code REFUSED} and {@code FAILED}, what to tell the user
 * @param model    for {@code CONNECTED}, the model or firmware, or empty when it isn't known
 * @param callsign for {@code CONNECTED}, the station callsign as the modem has it, or empty
 */
public record OpenResult(Outcome outcome, String message, String model, String callsign) {

    public enum Outcome {
        CONNECTED,
        /** The modem answered, but PactorRATT can't work with it. */
        REFUSED,
        FAILED,
        /** The user said no to a question. */
        CANCELLED
    }

    public static OpenResult connected(String model, String callsign) {
        return new OpenResult(Outcome.CONNECTED, "", model, callsign);
    }

    public static OpenResult refused(String message) {
        return new OpenResult(Outcome.REFUSED, message, "", "");
    }

    public static OpenResult failed(String message) {
        return new OpenResult(Outcome.FAILED, message, "", "");
    }

    public static OpenResult cancelled() {
        return new OpenResult(Outcome.CANCELLED, "", "", "");
    }

    public OpenResult {
        message = message == null ? "" : message;
        model = model == null ? "" : model;
        callsign = callsign == null ? "" : callsign;
    }

    public boolean connected() {
        return outcome == Outcome.CONNECTED;
    }
}
