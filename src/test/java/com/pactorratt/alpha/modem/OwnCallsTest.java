package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each modem takes as the user's callsigns, by its manual. */
class OwnCallsTest {

    private static final ModemDrivers MODEMS = ModemDrivers.builtIn(() -> null);

    private static List<ModemType> only(String id) {
        return List.of(MODEMS.type(id));
    }

    private static String callsign(String modem, String callsign) {
        return new OwnCalls(callsign, "N0AAA").callsignProblem(only(modem));
    }

    private static String pactor(String modem, String callsign) {
        return OwnCalls.onlyPactor(callsign).pactorProblem(only(modem));
    }

    // ---- MYCALL

    @ParameterizedTest
    @ValueSource(strings = {"N7ML", "n7ml ", "N7ML-0", "N7ML-5", "N7ML-15", "WX2BBB-15", "3DA0RU"})
    void bothPkModemsTakeOneWithAnSsid(String callsign) {
        assertNull(callsign("pk232", callsign));
        assertNull(callsign("pk900", callsign));
    }

    @ParameterizedTest
    @ValueSource(strings = {"N7ML-16", "N7ML-", "N7ML-A", "KJ7RBSX", "N7ML/P", "K6RFK/ZL", "ZL/K6RFK", "N7ML.P", "N7 ML", "123",
            "AA6DW/", "/AA6DW", "AA6DW/AA6DW-16", "AA6DW/AA6DW/AA6DW", "AA6DW/KJ7RBSX"})
    void neitherTakesWhatTheManualDoesNotAllow(String callsign) {
        assertTrue(callsign("pk232", callsign).startsWith(callsign + " can't be your Callsign.\nMYCALL in a PK-232 "), callsign);
        assertTrue(callsign("pk900", callsign).startsWith(callsign + " can't be your Callsign.\nMYCALL in a PK-900 "), callsign);
    }

    /** It has two radio ports, and a PK-232 one. */
    @ParameterizedTest
    @ValueSource(strings = {"AA6DW/AA6DW", "AA6DW-1/AA6DW-2", "AA6DW/KJ7RBS-7", "K1A/WX2BBB"})
    void onlyAPk900TakesTwo(String callsign) {
        assertNull(callsign("pk900", callsign));
        assertNotNull(callsign("pk232", callsign));
    }

    @Test
    void itMayBeEmpty() {
        for (ModemType modem : MODEMS.types()) {
            assertNull(new OwnCalls("", "N0AAA").problem(List.of(modem)), modem.name());
        }
    }

    /** They only have one callsign, so whatever is saved for another modem doesn't matter. */
    @Test
    void theOthersHaveNone() {
        assertEquals(List.of("pk232", "pk900"), MODEMS.types().stream().filter(modem -> modem.callsignUse() != null)
                .map(ModemType::id).toList());
        assertNull(new OwnCalls("AA6DW/AA6DW", "AA6DW").problem(only("ptc2e")));
        assertNull(new OwnCalls("AA6DW/AA6DW", "AA6DW").problem(only("dxp38")));
    }

    // ---- the one for Pactor

    @ParameterizedTest
    @CsvSource({"N7ML, ALL", "N7ML/P, ALL", "K6RFK/ZL, ALL", "ZL/K6RFK, ALL", "KH6/N7ML, ALL", "N7ML-5, ALL", "N7ML.P, PK",
            "N7ML_P, PK", "WX2BBB/P, ALL", "WX2BBB/QRP, NONE", "N7ML P, NONE", "N7MLÄ/P, NONE"})
    void howLongAndWithWhat(String callsign, String who) {
        for (ModemType modem : MODEMS.types()) {
            boolean takes = who.equals("ALL") || who.equals("PK") && modem.callsignUse() != null;
            String problem = pactor(modem.id(), callsign);
            assertEquals(takes, problem == null, modem.name() + ": " + problem);
            assertTrue(takes || problem.startsWith(callsign + " can't be your Pactor Callsign.\n"), problem);
        }
    }

    /** Needed by every modem, and by the logs, which only get the callsign in it. */
    @Test
    void itHasToHaveACallsignInIt() {
        for (ModemType modem : MODEMS.types()) {
            assertEquals("Enter your callsign, such as N0CALL.", pactor(modem.id(), " "));
            for (String none : new String[] {"TEST", "QRP/P", "123", "N7"}) {
                assertTrue(pactor(modem.id(), none).startsWith("There is no callsign in " + none + "."), modem.name());
            }
        }
    }

    /** That is for the two radio ports of packet, and short ones would fit. */
    @Test
    void notTheSameTwice() {
        assertEquals("K1A/K1A is the same callsign twice. In Pactor it is only K1A.", pactor("pk900", "k1a/k1a"));
        assertEquals("AA6DW/AA6DW is the same callsign twice. In Pactor it is only AA6DW.", pactor("ptc2", "AA6DW/AA6DW"));
        assertNull(pactor("pk900", "K1A/K1B"));
    }

    // ---- while no modem is set up

    @Test
    void oneModemThatTakesItIsEnough() {
        List<ModemType> all = MODEMS.types();
        assertNull(new OwnCalls("AA6DW/AA6DW", "N7ML.P").problem(all));
        String problem = new OwnCalls("N7ML/P", "N7ML").problem(all);
        assertTrue(problem.startsWith("N7ML/P can't be your Callsign.\nIt is one callsign of up to 6 letters and digits"), problem);
        problem = OwnCalls.onlyPactor("WX2BBB/QRP").problem(all);
        assertEquals("WX2BBB/QRP can't be your Pactor Callsign.\nIt has room for 8 characters, such as N0CALL or N0CALL/P.", problem);
    }

    /** A new installation has the first modem without the user having picked it, and no COM port. */
    @Test
    void untilAPortIsSetTheFirstModemIsNobodysChoice() {
        OptionValues options = new OptionValues();
        assertEquals(MODEMS.types(), MODEMS.usersOrAll("pk232", options));
        assertEquals(List.of("ptc2e"), MODEMS.usersOrAll("ptc2e", options).stream().map(ModemType::id).toList());
        options.set(Pk232Modem.PORT.port, "COM3");
        assertEquals(List.of("pk232"), MODEMS.usersOrAll("pk232", options).stream().map(ModemType::id).toList());
    }

    /** The texts end up in message windows, which are as wide as their longest line. */
    @Test
    void noLineIsTooWide() {
        Stream<String> problems = MODEMS.types().stream().flatMap(modem -> Stream.of(modem.pactorCallsignProblem("WX2BBB/QRP"),
                modem.pactorCallsignProblem("N7ML P"), modem.callsignUse() == null ? "" : modem.callsignProblem("N7ML/P")));
        problems.flatMap(String::lines).forEach(line -> assertTrue(line.length() <= 110, line));
    }
}
