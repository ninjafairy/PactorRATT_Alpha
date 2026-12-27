package com.pactorratt.alpha.onair;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.pactorratt.alpha.radio.Frequency;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

/**
 * One station on the air, as the server gets it. {@code docs/On_Air_Report_Format.md} has the rules, and the server
 * is built by them, so a change here has to be made there too.
 *
 * @param callsign  one that {@link #isCallsign} takes
 * @param stationId one that {@link #isStationId} takes
 * @param centerKhz from {@link #centerKhz}
 * @param status    what the user says about the station, from {@link StatusText}; may be empty
 * @param locator   6 characters, from {@link com.pactorratt.alpha.radio.GridSquare}
 * @param level     the highest Pactor level it can reach, from 1 to 4
 * @param modem     the type of the connected modem, as {@link com.pactorratt.alpha.modem.ModemType#folder} has it
 * @param software  the program and its build
 * @param simulated true from a test station, which isn't really on the air
 */
public record OnAirReport(String callsign, String stationId, BigDecimal centerKhz, String activity, String status, String locator,
                          int level, String modem, String software, boolean simulated) {

    public static final String IDLE = "Idle";
    public static final String LISTENING = "Listening";
    public static final String CQ = "CQ";
    public static final String FEC = "FEC";
    /** Off the air. */
    public static final String QRT = "QRT";
    private static final String CALLING = "Calling ";
    private static final String QSO = "QSO";

    private static final int LONGEST_ACTIVITY = 40;
    private static final Pattern CALLSIGN = Pattern.compile("(?=.*[A-Z])(?=.*[0-9])[A-Z0-9/]{3,16}");
    private static final Pattern STATION_ID = Pattern.compile("[A-Za-z0-9]{8}");
    private static final String STATION_ID_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public OnAirReport {
        activity = activity.length() > LONGEST_ACTIVITY ? activity.substring(0, LONGEST_ACTIVITY) : activity;
    }

    public static String calling(String callsign) {
        return CALLING + callsign;
    }

    /** @param callsign may be empty, when the modem didn't say who it is */
    public static String linkedWith(String callsign) {
        return callsign.isEmpty() ? QSO : QSO + " with " + callsign;
    }

    /** True for a call or an FEC send, which isn't reported by itself and is over soon. */
    boolean isPassing() {
        return activity.equals(FEC) || activity.startsWith(CALLING);
    }

    OnAirReport doing(String other) {
        return new OnAirReport(callsign, stationId, centerKhz, other, status, locator, level, modem, software, simulated);
    }

    /**
     * The middle of the signal, for a radio on USB: the dial frequency and the modem's tones on top.
     *
     * @param toneCenterHz the middle of the modem's two tones
     */
    public static BigDecimal centerKhz(Frequency dial, int toneCenterHz) {
        BigDecimal center = dial.khz().add(BigDecimal.valueOf(toneCenterHz).movePointLeft(3))
                .setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        // Without this, 14000 would be written as 1.4E+4.
        return center.scale() < 0 ? center.setScale(0, RoundingMode.UNNECESSARY) : center;
    }

    /** Settings take any text as a callsign, and the server doesn't. */
    public static boolean isCallsign(String text) {
        return CALLSIGN.matcher(text).matches();
    }

    public static boolean isStationId(String text) {
        return STATION_ID.matcher(text).matches();
    }

    /** Tells two stations with the same callsign apart, and says nothing about the computer. */
    public static String newStationId() {
        SecureRandom random = new SecureRandom();
        StringBuilder id = new StringBuilder();
        while (id.length() < 8) {
            id.append(STATION_ID_CHARACTERS.charAt(random.nextInt(STATION_ID_CHARACTERS.length())));
        }
        return id.toString();
    }

    /** One line of JSON. */
    String toJson(Instant now) {
        JsonObject json = new JsonObject();
        json.addProperty("callsign", callsign);
        json.addProperty("station", stationId);
        json.addProperty("cf_khz", centerKhz);
        json.addProperty("activity", activity);
        json.addProperty("status", status);
        json.addProperty("locator", locator);
        json.addProperty("mode", "PACTOR");
        json.addProperty("level", level);
        json.addProperty("modem", modem);
        json.addProperty("software", software);
        json.addProperty("last_seen_utc", now.truncatedTo(ChronoUnit.SECONDS).toString());
        json.addProperty("source", "ptr");
        json.addProperty("simulated", simulated);
        return GSON.toJson(json);
    }
}
