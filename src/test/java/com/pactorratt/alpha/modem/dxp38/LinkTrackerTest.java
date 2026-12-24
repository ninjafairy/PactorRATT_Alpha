package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the modem's reports become, by the examples in E2005 (4.7 and 4.8), and what happens when they are missing, come
 * twice, or are worded differently.
 */
class LinkTrackerTest {

    private static final int STANDBY_LIGHT = 0x20;
    private static final int LINKED_AND_SENDING = 0x0A;

    private final RecordingListener heard = new RecordingListener();
    private long time = 1_000_000;
    private final LinkTracker tracker = new LinkTracker(heard, new DebugLog(Path.of("target")), () -> time);
    private final ReportReader reader = new ReportReader(code -> "");

    @BeforeEach
    void start() {
        says("80 7A 80 0D");
        tracker.start();
        heard.events.clear();
        heard.states.clear();
    }

    private void says(String hex) {
        byte[] bytes = HexFormat.ofDelimiter(" ").parseHex(hex);
        reader.read(bytes, bytes.length, tracker::report);
    }

    private List<String> events() {
        return heard.only("up", "down", "call", "fec", "text", "lost");
    }

    private Role role() {
        return heard.states.stream().map(LinkState::role).filter(Objects::nonNull).reduce((a, b) -> b).orElse(null);
    }

    /** The lights, asked twice as the driver does it. */
    private void lightsShow(int lit) {
        tracker.lights(lit);
        time += 5_000;
        tracker.lights(lit);
    }

    @Test
    void aCall() {
        tracker.calling("K9GWT", true);
        assertTrue(tracker.busy());
        assertEquals("calling", tracker.state().modeName());
        assertFalse(tracker.ours());
        says("80 19");
        says("80 2B 80 4B 80 39 80 47 80 57 80 54 80 00");
        assertEquals(List.of("up K9GWT via LONGPATH"), events());
        assertNull(role());
        assertFalse(tracker.ours());
        says("80 7A 80 0E");
        assertEquals(Role.ISS, role());
        assertTrue(tracker.ours());
        says("80 7A 80 08 80 7A 80 01");
        assertEquals(new LinkState(Mode.ARQ, "P-MODE link", Role.ISS, Activity.TRAFFIC,
                new LinkState.Speed("P-I 100", 100)), tracker.state());
        says("80 7A 80 0F");
        assertEquals(Role.IRS, role());
        assertFalse(tracker.ours());
        says("42 59 45");
        says("80 23 80 00 80 7A 80 0D");
        assertEquals(List.of("up K9GWT via LONGPATH", "text BYE", "down the link was disconnected"), events());
        assertFalse(tracker.busy());
        assertEquals(new LinkState(Mode.STANDBY, "P-MODE standby", null, Activity.STANDBY, null), tracker.state());
        assertEquals(tracker.state(), heard.states.getLast());
    }

    /** With the type of request as in the table, and as in the example. */
    @Test
    void beingCalled() {
        for (String request : List.of("80 2D 80 04 80 00", "80 2D 80 02 80 00")) {
            heard.events.clear();
            says(request);
            assertEquals(List.of(), events());
            says("80 2B 80 4B 80 39 80 43 80 57 80 00 80 7A 80 0F 48 49 80 7A 80 0E");
            assertEquals(List.of("up K9CW", "text HI"), events());
            assertTrue(tracker.ours());
            says("80 07 80 23 80 00 80 7A 80 0D");
            assertEquals("down the link was disconnected", events().getLast());
        }
    }

    /** It says each thing only once, so what came before the link still counts. */
    @Test
    void theRoleBeforeTheLink() {
        tracker.calling("K9GWT", false);
        says("80 19 80 7A 80 0E 80 7A 80 08 80 7A 80 04");
        assertFalse(tracker.ours());
        says("80 2B 80 4B 80 39 80 47 80 57 80 54 80 00");
        assertEquals(Role.ISS, role());
        assertEquals("P-I 100", tracker.state().speed().label());
        assertTrue(tracker.ours());
    }

    @Test
    void noReportOfWhoIsSending() {
        tracker.calling("K9GWT", false);
        says("80 19 80 2B 80 4B 80 00");
        tracker.tick();
        assertNull(role());
        time += 4_100;
        tracker.tick();
        assertEquals(Role.ISS, role());
        assertTrue(tracker.ours());
        says("80 23 80 00 80 2B 80 4B 80 00");
        time += 4_100;
        tracker.tick();
        assertEquals(Role.IRS, role());
        assertFalse(tracker.ours());
    }

    /** What the modem says before it has taken the new command is about the last one. */
    @Test
    void lateReportsAreNotTakenForTheNextCall() {
        tracker.calling("K9GWT", false);
        says("80 24 80 00 80 7A 80 0D");
        time += 1_100;
        tracker.tick();
        assertTrue(tracker.busy());
        assertEquals(List.of(), events());
        says("80 19 80 24 80 00");
        assertEquals(List.of("call failed"), events());
        assertFalse(tracker.busy());
        says("80 7A 80 0D 80 24 80 00");
        assertEquals(List.of("call failed"), events());
    }

    @Test
    void anEndThatIsSaidTwiceIsOneEnd() {
        says("80 2B 80 4B 80 00 80 2B 80 4B 80 00 80 7A 80 0F");
        assertEquals(List.of("up K"), events());
        says("80 24 80 00 80 24 80 00 80 23 80 00 80 7A 80 0D");
        time += 1_100;
        tracker.tick();
        assertEquals(List.of("up K", "down the link failed"), events());
    }

    /** The reason may come after it, so there is a moment to wait. Nothing is sent in it. */
    @Test
    void onlyStandbyIsReported() {
        says("80 2B 80 4B 80 00 80 7A 80 0E");
        assertTrue(tracker.ours());
        says("80 7A 80 0D");
        assertFalse(tracker.ours());
        tracker.tick();
        assertEquals(List.of("up K"), events());
        time += 1_100;
        tracker.tick();
        assertEquals(List.of("up K", "down the modem is back in standby"), events());

        // Something else after it means that it wasn't one.
        tracker.calling("K9GWT", false);
        says("80 19 80 7A 80 0D 80 7A 80 04");
        time += 1_100;
        tracker.tick();
        assertTrue(tracker.busy());
        says("80 7A 80 0D");
        time += 1_100;
        tracker.tick();
        assertEquals("call failed", events().getLast());
    }

    @Test
    void onlyTheLightsShowTheEnd() {
        says("80 2B 80 4B 80 00 80 7A 80 0E");
        tracker.lights(LINKED_AND_SENDING);
        lightsShow(STANDBY_LIGHT);
        assertEquals(List.of("up K", "down the modem's standby light is on"), events());
    }

    /** If they never showed the link, they are of no use for its end either. A good link must not be ended by that. */
    @Test
    void lightsThatNeverShowedTheLink() {
        says("80 2B 80 4B 80 00 80 7A 80 0E");
        lightsShow(STANDBY_LIGHT);
        assertEquals(List.of("up K"), events());
        assertTrue(tracker.linked());
        // Once, for a moment, isn't enough either.
        tracker.lights(LINKED_AND_SENDING);
        tracker.lights(STANDBY_LIGHT);
        tracker.lights(LINKED_AND_SENDING);
        time += 4_100;
        tracker.lights(STANDBY_LIGHT);
        assertTrue(tracker.linked());
    }

    @Test
    void onlyTheLightsShowTheLink() {
        tracker.calling("K9GWT", false);
        says("80 19");
        lightsShow(LINKED_AND_SENDING);
        assertEquals(List.of("up K9GWT"), events());
        says("80 23 80 00");
        // A station that called, but nobody said which.
        lightsShow(LINKED_AND_SENDING);
        assertEquals("up ", events().getLast());
        // Its callsign comes late. That is no second link.
        says("80 2B 80 00");
        assertEquals(3, events().size());
    }

    /** The number is one in the table (3.5), and another in the example (4.8). */
    @Test
    void sendingFec() throws Exception {
        for (String report : List.of("80 7A 80 14", "80 7A 80 12")) {
            heard.events.clear();
            tracker.sendingFec(Fec.pactor1(200, 3));
            says("80 1C");
            assertFalse(tracker.ours());
            assertFalse(tracker.awaitFec(10));
            says(report);
            assertTrue(tracker.awaitFec(10));
            assertTrue(tracker.ours());
            assertEquals(new LinkState(Mode.FEC, "P-MODE FEC", null, Activity.TRAFFIC,
                    new LinkState.Speed("P-I 200", 200)), tracker.state());
            says("80 07");
            assertEquals(List.of(), events());
            says("80 7A 80 0D");
            assertEquals(List.of("fec ended"), events());
            assertFalse(tracker.ours());
        }
    }

    /** Between two blocks the light may be off. That only counts once it should be over. */
    @Test
    void theLightsAndFec() {
        tracker.sendingFec(Fec.pactor1(100, 2));
        says("80 1C 80 7A 80 14");
        tracker.lights(0x02);
        lightsShow(STANDBY_LIGHT);
        assertEquals(List.of(), events());
        says("80 07");
        lightsShow(STANDBY_LIGHT);
        assertEquals(List.of("fec ended"), events());
    }

    /** Then the driver ends it, so that the modem doesn't go on transmitting while the program shows nothing of it. */
    @Test
    void whatNeverEnds() {
        tracker.calling("K9GWT", false);
        says("80 19");
        time += 112_000;
        assertFalse(tracker.overdue());
        time += 20_000;
        assertTrue(tracker.overdue());
        tracker.noEndReported();
        assertFalse(tracker.overdue());

        tracker.sendingFec(Fec.pactor1(100, 2));
        says("80 1C 80 7A 80 14");
        time += 600_000;
        assertFalse(tracker.overdue());
        says("80 07");
        time += 20_000;
        assertFalse(tracker.overdue());
        time += 11_000;
        assertTrue(tracker.overdue());
        tracker.noEndReported();
        assertEquals(List.of("call failed", "fec ended"), events());

        // The modem doesn't even confirm the end.
        tracker.sendingFec(Fec.pactor1(100, 2));
        says("80 1C 80 7A 80 14");
        tracker.ending(Command.DISCONNECT);
        time += 29_000;
        assertFalse(tracker.overdue());
        time += 2_000;
        assertTrue(tracker.overdue());
        tracker.noEndReported();

        says("80 2B 80 4B 80 00 80 7A 80 0E");
        time += 3_600_000;
        assertFalse(tracker.overdue());
    }

    @Test
    void whatIsGivenUpFromHere() {
        tracker.calling("K9GWT", false);
        says("80 19");
        tracker.abandoned();
        says("80 24 80 00 80 7A 80 0D");
        assertEquals(List.of(), events());
        says("80 2B 80 4B 80 00");
        tracker.abandoned();
        tracker.sendingFec(Fec.pactor1(100, 2));
        says("80 1C 80 7A 80 14");
        tracker.abandoned();
        tracker.sendingFec(Fec.pactor1(100, 2));
        tracker.didNotStart();
        assertEquals(List.of("up K", "down aborted", "fec ended"), events());
    }

    /** The program takes a CR and an LF that come apart for two line ends. */
    @Test
    void lineEndsThatArriveApart() {
        says("61 0D");
        says("0A 62 0D 0A");
        says("0A");
        says("0D");
        says("80 7A 80 00 0A 63");
        assertEquals(List.of("text a\\r", "text b\\r", "text \\n", "text \\r", "text c"), events());
    }

    /** The modem reports the end right behind the confirmation. The user knows, but a link that came up is news. */
    @Test
    void aCallThatIsBeingCancelled() {
        tracker.calling("K9GWT", false);
        says("80 19");
        tracker.cancelling();
        says("80 06 80 24 80 00 80 7A 80 0D");
        tracker.abandoned();
        assertEquals(List.of(), events());
        tracker.calling("K9GWT", false);
        says("80 19");
        tracker.cancelling();
        says("80 2B 80 4B 80 39 80 47 80 00 80 06 80 24 80 00");
        assertEquals(List.of("up K9G", "down the link failed"), events());
    }

    @Test
    void ownTextIsNotReceived() {
        says("80 2B 80 4B 80 00 80 7A 80 0E 80 31 6D 69 6E 65 80 7A 80 0F 74 68 65 69 72 73");
        assertEquals(List.of("up K", "text theirs"), events());
    }

    @Test
    void nothingMoreAfterwards() {
        tracker.stop();
        says("80 2B 80 4B 80 00 80 7A 80 0E 61");
        assertEquals(List.of(), heard.events);
        assertFalse(tracker.ours());
    }

    /** Another station can call while the setup is still going on. */
    @Test
    void aLinkDuringTheSetupIsToldAfterIt() {
        RecordingListener later = new RecordingListener();
        LinkTracker early = new LinkTracker(later, new DebugLog(Path.of("target")));
        ReportReader bytes = new ReportReader(code -> "");
        byte[] link = HexFormat.ofDelimiter(" ").parseHex("80 2B 80 4B 80 00 80 7A 80 0E");
        bytes.read(link, link.length, early::report);
        assertEquals(List.of(), later.events);
        assertFalse(early.ours());
        early.start();
        assertEquals(List.of("up K"), later.only("up"));
        assertTrue(early.ours());
        assertEquals(Role.ISS, later.states.getLast().role());
    }

    @Test
    void anotherMode() {
        says("80 7A 80 07");
        assertEquals(Mode.OTHER, tracker.state().mode());
        assertEquals("not P-MODE ($807A $8007)", tracker.state().modeName());
        says("80 7A 80 0C");
        assertEquals(new LinkState(Mode.LISTEN, "P-MODE Listen", null, Activity.STANDBY, null), tracker.state());
    }
}
