package com.pactorratt.alpha.radio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/**
 * A radio dial frequency, in kHz to the nearest 1 Hz. No offset is applied for the TNC's audio tones.
 *
 * <p>The range is 1 MHz to 500 MHz in both units. As a number, that is 1000 and up in kHz and 500 and
 * down in MHz, so a frequency typed in the wrong unit is always refused instead of misread.
 *
 * @param khz always within range, with exactly three decimals
 */
public record Frequency(BigDecimal khz) {

    public static final BigDecimal MIN_KHZ = new BigDecimal("1000");
    public static final BigDecimal MAX_KHZ = new BigDecimal("500000");

    /** Decimals of a kHz that are kept: 1 Hz. */
    private static final int KHZ_DECIMALS = 3;

    /** Digits with at most one period. No sign, comma, or exponent. */
    private static final Pattern TYPED = Pattern.compile("[0-9]+(\\.[0-9]*)?");
    /** MHz the way many radios show it, with a second period: {@code 14.088.37}. */
    private static final Pattern GROUPED_MHZ = Pattern.compile("([0-9]+\\.[0-9]+)\\.([0-9]*)");

    /** Rounds to 1 Hz. */
    public Frequency {
        khz = khz.setScale(KHZ_DECIMALS, RoundingMode.HALF_UP);
        if (!inRange(khz)) {
            throw new IllegalArgumentException("Out of range: " + khz.toPlainString() + " kHz");
        }
    }

    /** The frequency for a kHz number, or null when it is out of range. */
    public static Frequency ofKhz(BigDecimal khz) {
        if (khz == null) {
            return null;
        }
        // Compared before rounding too, so a huge exponent is never written out in full.
        if (!inRange(khz)) {
            return null;
        }
        return new Frequency(khz);
    }

    /**
     * Reads what the operator typed, or null when it can't be used. In MHz a second period is left out, so
     * {@code 14.088.37} is 14.08837.
     */
    public static Frequency parse(String typed, FrequencyUnit unit) {
        String text = typed == null ? "" : typed.trim();
        if (unit == FrequencyUnit.MHZ) {
            text = GROUPED_MHZ.matcher(text).replaceFirst("$1$2");
        }
        if (!TYPED.matcher(text).matches()) {
            return null;
        }
        return ofKhz(new BigDecimal(text).movePointRight(unit.shift()));
    }

    /** Why {@link #parse} refused {@code typed}, for the operator. */
    public static String problem(String typed, FrequencyUnit unit) {
        if (parse(typed, unit.other()) != null) {
            return "That looks like " + unit.other().suffix() + ". This box is set to " + unit.suffix() + ".";
        }
        return "Enter " + plain(MIN_KHZ, unit) + " to " + plain(MAX_KHZ, unit) + " " + unit.suffix()
                + ", with a period for the decimal point.";
    }

    private static String plain(BigDecimal khz, FrequencyUnit unit) {
        return khz.movePointLeft(unit.shift()).setScale(0, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static boolean inRange(BigDecimal khz) {
        return khz.compareTo(MIN_KHZ) >= 0 && khz.compareTo(MAX_KHZ) <= 0;
    }

    /** Every digit down to 1 Hz, without the unit: {@code 14068.500} or {@code 14.068500}. */
    public String allDigits(FrequencyUnit unit) {
        return khz.movePointLeft(unit.shift()).setScale(KHZ_DECIMALS + unit.shift(), RoundingMode.UNNECESSARY)
                .toPlainString();
    }

    /**
     * {@link #allDigits} with trailing zeros dropped, but never past the 1 kHz digit:
     * {@code 14068.5}, {@code 14000}, {@code 7.200}. It is always the start of {@link #allDigits}.
     */
    public String digits(FrequencyUnit unit) {
        String all = allDigits(unit);
        int shortest = all.length() - KHZ_DECIMALS;
        int end = all.length();
        while (end > shortest && all.charAt(end - 1) == '0') {
            end--;
        }
        if (all.charAt(end - 1) == '.') {
            end--;
        }
        return all.substring(0, end);
    }

    /** {@link #digits} and the unit: {@code 14068.5 kHz}. */
    public String label(FrequencyUnit unit) {
        return digits(unit) + " " + unit.suffix();
    }

    /**
     * The step for one digit of {@link #allDigits}, as a power of ten in kHz: 0 is 1 kHz and -3 is
     * 1 Hz. Null when {@code index} isn't on a digit.
     */
    public Integer placeAt(int index, FrequencyUnit unit) {
        String all = allDigits(unit);
        if (index < 0 || index >= all.length() || all.charAt(index) == '.') {
            return null;
        }
        int digitsAfter = 0;
        for (int i = index + 1; i < all.length(); i++) {
            if (all.charAt(i) != '.') {
                digitsAfter++;
            }
        }
        return digitsAfter - KHZ_DECIMALS;
    }

    /** The index in {@link #allDigits} of the digit {@link #placeAt} calls {@code place}, or -1. */
    public int indexOfPlace(int place, FrequencyUnit unit) {
        for (int i = 0; i < allDigits(unit).length(); i++) {
            Integer at = placeAt(i, unit);
            if (at != null && at == place) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Moves the digit at {@code place} by {@code steps}, carrying into the digits before it. A move
     * that would leave the range changes nothing.
     */
    public Frequency stepped(int place, int steps) {
        Frequency moved = ofKhz(khz.add(BigDecimal.ONE.scaleByPowerOfTen(place).multiply(BigDecimal.valueOf(steps))));
        return moved == null ? this : moved;
    }
}
