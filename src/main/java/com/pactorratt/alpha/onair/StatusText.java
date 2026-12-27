package com.pactorratt.alpha.onair;

/** What the user says about the station in on-air reports. It ends up on a public web page, so not every character is allowed. */
public final class StatusText {

    public static final int LONGEST = 60;
    /** Beside English letters and digits. Without {@code < > & "}, which mean something on a web page. */
    private static final String MARKS = " .,?!'-:/()@#+=%*";

    private StatusText() {
    }

    /** {@code text} without what isn't allowed. A line end or a tab becomes a space. */
    public static String allowed(String text) {
        StringBuilder kept = new StringBuilder();
        for (char c : (text == null ? "" : text.replaceAll("\\s+", " ")).toCharArray()) {
            if (c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || MARKS.indexOf(c) >= 0) {
                kept.append(c);
            }
        }
        return kept.toString();
    }

    /** As it is sent: only what is allowed, no longer than {@link #LONGEST}, and without spaces around it. May be empty. */
    public static String tidy(String text) {
        String kept = allowed(text).strip();
        return kept.length() > LONGEST ? kept.substring(0, LONGEST).strip() : kept;
    }
}
