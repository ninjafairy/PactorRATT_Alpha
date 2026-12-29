package com.pactorratt.alpha.radio;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrequencyTest {

    private static final FrequencyUnit KHZ = FrequencyUnit.KHZ;
    private static final FrequencyUnit MHZ = FrequencyUnit.MHZ;

    private static Frequency khz(String khz) {
        return Frequency.ofKhz(new BigDecimal(khz));
    }

    @Test
    void theDecimalPointIsOptional() {
        assertEquals(khz("1400"), Frequency.parse("1400", KHZ));
        assertEquals(khz("1400"), Frequency.parse("1400.0", KHZ));
        assertEquals(khz("1400"), Frequency.parse(" 1400. ", KHZ));
        assertEquals(khz("7000"), Frequency.parse("7", MHZ));
    }

    @Test
    void bothUnitsAreKeptAsTheSameKhz() {
        assertEquals(new BigDecimal("14068.500"), Frequency.parse("14068.5", KHZ).khz());
        assertEquals(new BigDecimal("14068.500"), Frequency.parse("14.0685", MHZ).khz());
    }

    /** As many radios show it. Only in MHz: in kHz it would be another frequency. */
    @Test
    void aSecondPeriodIsLeftOutInMhz() {
        assertEquals(khz("14088.37"), Frequency.parse("14.088.37", MHZ));
        assertEquals(khz("7065"), Frequency.parse(" 7.065.000 ", MHZ));
        assertEquals("14.08837", Frequency.parse("14.088.37", MHZ).digits(MHZ));
        assertNull(Frequency.parse("14.088.37.0", MHZ));
        assertNull(Frequency.parse("14..08837", MHZ));
        assertNull(Frequency.parse("14.088.37", KHZ));
        assertTrue(Frequency.problem("14.088.37", KHZ).startsWith("That looks like MHz."));
    }

    @Test
    void roundsToOneHertz() {
        assertEquals(khz("14068.501"), Frequency.parse("14068.5006", KHZ));
        assertEquals(khz("14068.5"), Frequency.parse("14.0685004", MHZ));
    }

    @Test
    void unusableEntriesAreRefused() {
        for (String typed : List.of("", " ", ".", "abc", "14,068.5", "14068,5", "14.068.500", "-14068", "+14068",
                "1e4", "14068.5 kHz", "0", "999.999", "500000.001", "99999999999999999999")) {
            assertNull(Frequency.parse(typed, KHZ), () -> "accepted " + typed);
        }
        assertNull(Frequency.parse(null, KHZ));
        assertNotNull(Frequency.parse("1000", KHZ));
        assertNotNull(Frequency.parse("500000", KHZ));
        assertNotNull(Frequency.parse("1", MHZ));
        assertNotNull(Frequency.parse("500", MHZ));
    }

    /** Nothing the program accepts in one unit may be accepted in the other as something else. */
    @Test
    void theWrongUnitIsAlwaysRefusedAndSaid() {
        for (String khz : List.of("1000", "1800", "14068.5", "144300", "500000")) {
            assertNull(Frequency.parse(khz, MHZ), khz);
            assertTrue(Frequency.problem(khz, MHZ).startsWith("That looks like kHz."), khz);
        }
        for (String mhz : List.of("1", "1.8", "14.0685", "144.3", "500")) {
            assertNull(Frequency.parse(mhz, KHZ), mhz);
            assertTrue(Frequency.problem(mhz, KHZ).startsWith("That looks like MHz."), mhz);
        }
        assertEquals("Enter 1000 to 500000 kHz, with a period for the decimal point.", Frequency.problem("", KHZ));
        assertEquals("Enter 1 to 500 MHz, with a period for the decimal point.", Frequency.problem("abc", MHZ));
    }

    @Test
    void trailingZerosDropButNeverPastTheKilohertzDigit() {
        assertEquals("14000 kHz", khz("14000").label(KHZ));
        assertEquals("14068.5 kHz", khz("14068.5").label(KHZ));
        assertEquals("14068.05 kHz", khz("14068.05").label(KHZ));
        assertEquals("14068.505 kHz", khz("14068.505").label(KHZ));
        assertEquals("7.200 MHz", khz("7200").label(MHZ));
        assertEquals("14.000 MHz", khz("14000").label(MHZ));
        assertEquals("14.0685 MHz", khz("14068.5").label(MHZ));
        assertEquals("14.068505 MHz", khz("14068.505").label(MHZ));
    }

    /** The screen draws the hidden zeros straight after the shown digits. */
    @Test
    void shownDigitsAreTheStartOfAllDigits() {
        for (String khz : List.of("1000", "7200", "14000", "14068.5", "14068.505", "500000")) {
            for (FrequencyUnit unit : FrequencyUnit.values()) {
                Frequency f = khz(khz);
                assertTrue(f.allDigits(unit).startsWith(f.digits(unit)), khz + " " + unit);
                assertEquals(f, Frequency.parse(f.digits(unit), unit), "the box reads back what it shows");
            }
        }
    }

    @Test
    void eachDigitKnowsItsPlace() {
        Frequency f = khz("14068.5");
        assertEquals("14068.500", f.allDigits(KHZ));
        assertEquals(4, f.placeAt(0, KHZ));
        assertEquals(0, f.placeAt(4, KHZ));
        assertNull(f.placeAt(5, KHZ), "the decimal point");
        assertEquals(-1, f.placeAt(6, KHZ));
        assertEquals(-3, f.placeAt(8, KHZ));
        assertNull(f.placeAt(9, KHZ));

        assertEquals("14.068500", f.allDigits(MHZ));
        assertEquals(3, f.placeAt(1, MHZ));
        assertNull(f.placeAt(2, MHZ));
        assertEquals(0, f.placeAt(5, MHZ));
        assertEquals(-3, f.placeAt(8, MHZ));

        for (FrequencyUnit unit : FrequencyUnit.values()) {
            for (int i = 0; i < f.allDigits(unit).length(); i++) {
                Integer place = f.placeAt(i, unit);
                if (place != null) {
                    assertEquals(i, f.indexOfPlace(place, unit));
                }
            }
        }
        assertEquals(-1, f.indexOfPlace(5, KHZ));
    }

    @Test
    void steppingCarriesAndStopsAtTheEnds() {
        assertEquals(khz("14068.6"), khz("14068.5").stepped(-1, 1));
        assertEquals(khz("14069"), khz("14068.9").stepped(-1, 1), "9 up carries");
        assertEquals(khz("14067.9"), khz("14068").stepped(-1, -1), "0 down borrows");
        assertEquals(khz("10000"), khz("9999").stepped(0, 1));
        assertEquals(khz("14068.503"), khz("14068.5").stepped(-3, 3));
        assertEquals(khz("1000"), khz("1000").stepped(-3, -1), "stays put at the bottom");
        assertEquals(khz("500000"), khz("500000").stepped(0, 1), "stays put at the top");
        assertEquals(khz("7200"), khz("7200").stepped(4, -1), "no jump to the limit");
    }

    @Test
    void bandsIncludeTheirEdges() {
        assertEquals("20M", HamBand.of(khz("14000")).label());
        assertEquals("20M", HamBand.of(khz("14350")).label());
        assertNull(HamBand.of(khz("14350.001")));
        assertNull(HamBand.of(khz("13999.999")));
        assertEquals("160M", HamBand.of(khz("1800")).label());
        assertEquals("30M", HamBand.of(khz("10140")).label());
        assertEquals("70CM", HamBand.of(khz("432000")).label());
        assertNull(HamBand.of(khz("1400")));
    }
}
