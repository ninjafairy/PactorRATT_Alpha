package com.pactorratt.alpha.logging;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ContactTimeTest {

    private static final ZoneId DENVER = ZoneId.of("America/Denver");
    /** 18:32:05 on 2026-12-21 in Denver. */
    private static final Instant NOW = Instant.parse("2026-12-22T01:32:05Z");

    @Test
    void showsLocalTimeAndReadsItBack() {
        assertEquals("2026-12-21 18:32:05", ContactTime.show(NOW, DENVER));
        assertEquals(NOW, ContactTime.parse("2026-12-21 18:32:05", DENVER, NOW));
        assertEquals("", ContactTime.show(null, DENVER));
    }

    @Test
    void secondsAndLeadingZerosAreOptional() {
        Instant expected = Instant.parse("2026-07-04T15:05:00Z");
        assertEquals(expected, ContactTime.parse("2026-07-04 09:05", DENVER, NOW));
        assertEquals(expected, ContactTime.parse("  2026-7-4   9:05 ", DENVER, NOW));
    }

    @Test
    void aTimeAloneIsTheLastTimeTheClockReadThat() {
        assertEquals(Instant.parse("2026-12-22T01:10:00Z"), ContactTime.parse("18:10", DENVER, NOW));
        assertEquals(Instant.parse("2026-12-21T06:50:00Z"), ContactTime.parse("23:50", DENVER, NOW));
    }

    @Test
    void unreadableTimesAreRefused() {
        for (String bad : new String[] {null, "", "soon", "25:00", "18:61", "2026-02-30 10:00", "12/21/2026 18:32", "1832"}) {
            assertNull(ContactTime.parse(bad, DENVER, NOW), () -> "accepted " + bad);
        }
    }
}
