package com.pactorratt.alpha.onair;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.radio.Frequency;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OnAirReportTest {

    private static BigDecimal center(String dial, int toneCenterHz) {
        return OnAirReport.centerKhz(new Frequency(new BigDecimal(dial)), toneCenterHz);
    }

    static OnAirReport report(String activity) {
        return new OnAirReport("KJ7RBS", "7qK2m9Xa", center("14087.29", 2210), activity,
                "100W, dipole. Back at 20:00Z", "DN22rn", 1,
                "PK-232", "PactorRATT_Alpha 0.0.122", false);
    }

    /** The server is built by that document. */
    @Test
    void isTheExampleInTheFormatDocument() throws IOException {
        String document = Files.readString(Path.of("docs/On_Air_Report_Format.md"));
        String example = document.split("```json")[1].split("```")[0];
        JsonObject wanted = JsonParser.parseString(example).getAsJsonObject();
        String made = report("Listening").toJson(Instant.parse("2026-12-26T20:11:21.987Z"));
        // As text, so that the order of the fields and the way the number is written count too.
        assertEquals(wanted.toString(), made);
        assertTrue(made.contains("\"cf_khz\":14089.5,"), made);
    }

    /** The server is told every name that can come. */
    @Test
    void theDocumentNamesEveryModem() throws IOException {
        String document = Files.readString(Path.of("docs/On_Air_Report_Format.md"));
        String row = document.lines().filter(line -> line.startsWith("| `modem` |")).findFirst().orElseThrow();
        for (ModemType type : ModemDrivers.builtIn(() -> null).types()) {
            assertTrue(row.contains("`" + type.folder() + "`"), type.folder());
        }
    }

    @Test
    void aTestStationSaysSoAlsoInItsQrt() {
        OnAirReport real = report("Listening");
        OnAirReport test = new OnAirReport(real.callsign(), real.stationId(), real.centerKhz(), real.activity(), real.status(), real.locator(),
                real.level(), real.modem(), real.software(), true).doing(OnAirReport.QRT);
        JsonObject sent = JsonParser.parseString(test.toJson(Instant.now())).getAsJsonObject();
        assertTrue(sent.get("simulated").getAsJsonPrimitive().isBoolean());
        assertTrue(sent.get("simulated").getAsBoolean());
        assertEquals("QRT", sent.get("activity").getAsString());
        assertEquals("100W, dipole. Back at 20:00Z", sent.get("status").getAsString());
    }

    @Test
    void addsTheTonesToTheDial() {
        assertEquals("14089.5", center("14087.29", 2210).toString());
        assertEquals("14089.5", center("14088", 1500).toString());
        assertEquals("14089.501", center("14088.001", 1500).toString());
        assertEquals("14000", center("13998.5", 1500).toString());
        assertEquals("500002.21", center("500000", 2210).toString());
    }

    @Test
    void activityIsNeverLongerThanTheServerTakes() {
        assertEquals("QSO with W1AW", OnAirReport.linkedWith("W1AW"));
        assertEquals("QSO", OnAirReport.linkedWith(""));
        assertEquals("Calling W1AW", OnAirReport.calling("W1AW"));
        assertEquals(40, report("Calling " + "A".repeat(50)).activity().length());
    }

    @Test
    void takesOnlyWhatCanBeACallsign() {
        for (String fine : List.of("W1A", "KJ7RBS", "VE3/KJ7RBS/P", "9A1A")) {
            assertTrue(OnAirReport.isCallsign(fine), fine);
        }
        for (String wrong : List.of("", "W1", "NOCALL", "12345", "kj7rbs", "KJ7 RBS", "KJ7RBS!", "KJ7RBS/PORTABLE/1")) {
            assertFalse(OnAirReport.isCallsign(wrong), wrong);
        }
    }

    @Test
    void stationIdsAreEightRandomLettersAndDigits() {
        Set<String> made = new HashSet<>();
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            String id = OnAirReport.newStationId();
            assertTrue(OnAirReport.isStationId(id), id);
            made.add(id);
            all.append(id);
        }
        assertEquals(200, made.size());
        assertTrue(all.toString().matches("(?=.*[A-Z])(?=.*[a-z])(?=.*[0-9]).*"));
        for (String wrong : List.of("", "7qK2m9X", "7qK2m9Xab", "7qK2-9Xa")) {
            assertFalse(OnAirReport.isStationId(wrong), wrong);
        }
    }
}
