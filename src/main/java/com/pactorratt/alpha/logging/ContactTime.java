package com.pactorratt.alpha.logging;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;

/** Begin and End as the operator sees and types them: the PC's local time. */
public final class ContactTime {

    private static final DateTimeFormatter SHOWN =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", Locale.ROOT);
    private static final DateTimeFormatter TYPED_DATE_TIME =
            DateTimeFormatter.ofPattern("uuuu-M-d H:mm[:ss]", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TYPED_TIME =
            DateTimeFormatter.ofPattern("H:mm[:ss]", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private ContactTime() {
    }

    /** {@code 2026-12-21 18:32:05}, or blank for null. */
    public static String show(Instant instant, ZoneId zone) {
        return instant == null ? "" : SHOWN.format(instant.atZone(zone));
    }

    /**
     * Reads a date and time, or a time alone, with or without seconds. A time alone means the last time
     * the clock read that. Null when it can't be read.
     */
    public static Instant parse(String typed, ZoneId zone, Instant now) {
        String text = typed == null ? "" : typed.trim().replaceAll("\\s+", " ");
        try {
            return LocalDateTime.parse(text, TYPED_DATE_TIME).atZone(zone).toInstant();
        } catch (DateTimeParseException notADateAndTime) {
            // It may be a time alone.
        }
        try {
            LocalDateTime today = LocalTime.parse(text, TYPED_TIME).atDate(now.atZone(zone).toLocalDate());
            Instant instant = today.atZone(zone).toInstant();
            return instant.isAfter(now) ? today.minusDays(1).atZone(zone).toInstant() : instant;
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
