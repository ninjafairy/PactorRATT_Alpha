package com.pactorratt.alpha.modem;

import java.util.Locale;

/**
 * One way to send FEC.
 *
 * @param level the Pactor level, 1 to 4
 * @param speed in baud, or from Pactor-III on the speed level, from 1
 * @param cycle null when the level has no choice of one
 * @param times how many times each packet is sent
 */
public record Fec(int level, int speed, Cycle cycle, int times) {

    public enum Cycle { SHORT, LONG }

    public static Fec pactor1(int baud, int times) {
        return new Fec(1, baud, null, times);
    }

    /** Such as {@code P-II 200, long, x3}. */
    public String label() {
        return "P-" + roman(level) + " " + (level >= 3 ? "SL" : "") + speed
                + (cycle == null ? "" : ", " + cycleName(cycle).toLowerCase(Locale.ROOT)) + ", x" + times;
    }

    public static String levelName(int level) {
        return "Pactor-" + roman(level);
    }

    public String speedName() {
        return level >= 3 ? "Speed level " + speed : speed + " baud";
    }

    public static String cycleName(Cycle cycle) {
        return cycle == Cycle.SHORT ? "Short" : "Long";
    }

    /** Who it reaches, as a sentence. */
    public String readableBy() {
        return switch (level) {
            case 1 -> "Every Pactor station can read this.";
            case 2 -> "Only stations with Pactor-II or better can read this.";
            case 3 -> "Only stations with Pactor-III or better can read this.";
            default -> "Only stations with Pactor-4 can read this.";
        };
    }

    /** Such as {@code P2 200 LONG x3}, for {@code settings.json}. Never change it: it is in users' files. */
    public String saved() {
        return "P" + level + " " + speed + (cycle == null ? "" : " " + cycle) + " x" + times;
    }

    /** The fourth is written as a number. */
    private static String roman(int level) {
        return level > 3 ? String.valueOf(level) : "I".repeat(level);
    }
}
