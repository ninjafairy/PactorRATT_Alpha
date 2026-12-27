package com.pactorratt.alpha.radio;

import java.util.Locale;
import java.util.regex.Pattern;

/** A Maidenhead locator of 6 characters, such as {@code DN22rn}. */
public final class GridSquare {

    /** The subsquare in the middle of a square. */
    private static final String MIDDLE = "mm";
    private static final Pattern TYPED = Pattern.compile("[A-Ra-r]{2}[0-9]{2}([A-Xa-x]{2})?");

    private GridSquare() {
    }

    /**
     * What the user typed, with the case put right. With only 4 characters, it gets the middle of the square.
     *
     * @return null when it can't be used
     */
    public static String tidy(String typed) {
        String text = typed == null ? "" : typed.strip();
        if (!TYPED.matcher(text).matches()) {
            return null;
        }
        return text.substring(0, 4).toUpperCase(Locale.ROOT)
                + (text.length() == 4 ? MIDDLE : text.substring(4).toLowerCase(Locale.ROOT));
    }

    /** Why {@link #tidy} refused it, for the user. */
    public static String problem(String typed) {
        return typed == null || typed.isBlank()
                ? "On-air reports need your grid square, such as DN22rn or DN22."
                : typed.strip() + " isn't a grid square. It is two letters from A to R, two digits, and two letters "
                        + "from a to x, such as DN22rn. The last two can be left out.";
    }
}
