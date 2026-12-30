package com.pactorratt.alpha.radio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CallsignTest {

    @ParameterizedTest
    @CsvSource({
            // The two the user gave.
            "AA6DW/AA6DW, AA6DW", "KJ7RBS-7, KJ7RBS",
            "' kj7rbs ', KJ7RBS", "AA6DW-1/AA6DW-2, AA6DW", "KJ7RBS/N7ML, KJ7RBS",
            "N7ML/P, N7ML", "N7ML.P, N7ML", "N7ML/7, N7ML", "N7ML/MM, N7ML", "K6RFK/ZL, K6RFK",
            "ZL/K6RFK, K6RFK", "KH6/N7ML, N7ML", "VE3/N7ML, N7ML", "4/W1AW, W1AW", "LX/PA0ABC/P, PA0ABC",
            "3DA0RU, 3DA0RU", "2E0ABC, 2E0ABC", "4X1AB, 4X1AB", "9A1A, 9A1A", "S51A, S51A", "K1A, K1A",
            "GB13COL, GB13COL", "N0CALL, N0CALL",
            // A listener's, and one whose suffix ends with a digit.
            "RS12345, RS12345", "TM100, TM100"})
    void onlyTheCallsignIsLeft(String used, String bare) {
        assertEquals(bare, Callsign.bare(used));
    }

    @Test
    void whatHasNoCallsignInIt() {
        for (String none : new String[] {null, "", " ", "/", "QRP", "P", "7", "TEST", "N7", "-7"}) {
            assertEquals("", Callsign.bare(none), () -> "in " + none);
        }
    }

    @Test
    void onlyAWholeCallsignIsOne() {
        for (String whole : new String[] {"AA6DW", "K1A", "3DA0RU", "2E0ABC"}) {
            assertTrue(Callsign.isWhole(whole), whole);
        }
        for (String part : new String[] {"", "P", "ZL", "KH6", "VE3", "QRP", "12A", "N7ML/P", "N7ML-1", "n7ml"}) {
            assertFalse(Callsign.isWhole(part), part);
        }
    }

    @ParameterizedTest
    @CsvSource({"AA6DW/AA6DW, AA6DW", "AA6DW-1/aa6dw-2, AA6DW", "KJ7RBS-7, KJ7RBS", "KJ7RBS-10, KJ7RBS",
            "N7ML/P, N7ML/P", "ZL/K6RFK, ZL/K6RFK", "N7ML.P, N7ML.P", "AA6DW/KJ7RBS, AA6DW/KJ7RBS", "n7ml, N7ML"})
    void packetsPartsGoAndPortableStays(String used, String left) {
        assertEquals(left, Callsign.withoutPacketParts(used));
    }

    @Test
    void nothingStaysNothing() {
        assertEquals("", Callsign.withoutPacketParts(null));
        assertEquals("", Callsign.withoutPacketParts(" "));
    }
}
