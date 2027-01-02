package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.modem.LinkState;
import com.pactorratt.alpha.modem.LinkState.Activity;
import com.pactorratt.alpha.modem.LinkState.Mode;
import com.pactorratt.alpha.modem.LinkState.Role;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Execution(ExecutionMode.CONCURRENT)
class Pk232LinkTest {

    @TempDir
    Path folder;

    private final RecordingListener heard = new RecordingListener();
    private final List<Long> polls = new CopyOnWriteArrayList<>();
    private final List<String> notes = new CopyOnWriteArrayList<>();
    private final List<String> freed = new CopyOnWriteArrayList<>();
    private Pk232Link link;

    private Pk232Link link() {
        link = new Pk232Link(heard, () -> polls.add(System.nanoTime()), () -> freed.add("freed"),
                new DebugLog(folder), notes::add);
        return link;
    }

    @AfterEach
    void stop() {
        if (link != null) {
            link.stop();
        }
    }

    // ---- what each thing the TNC sends means

    private void tnc(int ctl, String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.ISO_8859_1);
        HostFrameCodec.Frame frame = new HostFrameCodec.Frame(ctl, bytes, bytes);
        link.hostEvent(HostEvent.of(HostFrameCodec.classifyCtl(ctl), frame));
    }

    @Test
    void timeoutDuringALinkWaitsForTheDisconnect() {
        link();
        tnc(0x50, "CONNECTED to N0BBB via LONGPATH\r\n");
        tnc(0x50, "Timeout\r\n");
        tnc(0x50, "DISCONNECTED: N0BBB\r\n");
        assertEquals(List.of("up N0BBB via LONGPATH", "down Timeout (N0BBB)"), heard.events);
    }

    @Test
    void timeoutWithoutALinkIsACallThatFailed() {
        link();
        tnc(0x50, "Timeout\r\n");
        tnc(0x50, "CONNECTED to N0BBB\r\n");
        tnc(0x50, "DISCONNECTED: N0BBB\r\n");
        tnc(0x50, "Timeout\r\n");
        assertEquals(List.of("call failed", "up N0BBB", "down DISCONNECTED: N0BBB", "call failed"), heard.events);
        assertEquals(3, freed.size(), "after each failed call and each link");
    }

    /** As after an abort, which sends no {@code DISCONNECTED:}. A later call must not look like a link. */
    @Test
    void aLinkThatOpmodeNoLongerShowsIsOver() {
        link();
        tnc(0x50, "CONNECTED to N0BBB\r\n");
        tnc(0x4F, "OPPG3R2000");
        tnc(0x4F, "OPPt0R2000");
        tnc(0x50, "Timeout\r\n");
        assertEquals(List.of("up N0BBB", "down OPMODE Standby (no $50 DISCONNECTED)", "call failed"),
                heard.only("up", "down", "call"));
    }

    /** The first reply after {@code CONNECTED} may have been on its way already. */
    @Test
    void oneReplyFromJustBeforeTheLinkDoesNotEndIt() {
        link();
        tnc(0x50, "CONNECTED to N0BBB\r\n");
        tnc(0x4F, "OPPt0R2000");
        assertEquals(List.of("up N0BBB"), heard.only("up", "down"));
        tnc(0x4F, "OPPt0R2000");
        assertEquals(2, heard.only("up", "down").size());
    }

    @Test
    void opmodeGivesModeRoleAndSpeedButNotActivity() {
        link();
        tnc(0x4F, "OPPG4S2000");
        assertEquals(List.of(new LinkState(Mode.ARQ, "Pactor ARQ", Role.ISS, null, new LinkState.Speed("200", 200))),
                heard.states);
    }

    @Test
    void connectFramesAreNotText() {
        link();
        tnc(0x3F, ">N0ZZZ <C>\r\n");
        tnc(0x3F, "FEC Norm");
        tnc(0x3F, "al >N0ZZZ\r\n");
        // Typed by the other station during a link.
        tnc(0x30, ">N0ZZZ <C>\r\n");
        assertEquals(List.of("heard call to N0ZZZ", "text FEC Norm", "text al >N0ZZZ\\r\\n",
                "text >N0ZZZ <C>\\r\\n"), heard.events);
    }

    @Test
    void nothingIsHeardOnceStopped() {
        link().stop();
        tnc(0x50, "CONNECTED to N0BBB\r\n");
        tnc(0x50, "4");
        assertEquals(List.of(), heard.events);
        assertEquals(List.of(), polls);
    }

    // ---- polling

    /** Their thread can take a while to start on a busy PC. */
    private void waitForPolls(int count) throws InterruptedException {
        for (int i = 0; i < 500 && polls.size() < count; i++) {
            Thread.sleep(10);
        }
    }

    @Test
    void eachActivityPushIsFollowedByOnePoll() throws Exception {
        link();
        tnc(0x50, "4");
        waitForPolls(1);
        tnc(0x50, "3");
        waitForPolls(2);
        Thread.sleep(150);
        assertEquals(2, polls.size());
        assertEquals(List.of(), notes);
    }

    @Test
    void idleAsIrsIsPolledEveryCycleUntilTheRoleChanges() throws Exception {
        link();
        tnc(0x50, "CONNECTED to N0BBB\r\n");
        tnc(0x4F, "OPPG3R2000");
        // From here, because the first poll itself can be late on a busy PC.
        long start = System.nanoTime();
        tnc(0x50, "3");
        waitForPolls(1);
        assertEquals(1, polls.size(), "only the push's own poll so far");
        Thread.sleep(Pk232Link.IDLE_WATCH_ARM_MS + 3 * Pk232Link.CYCLE_MS + 200);
        assertEquals(4, polls.size());
        for (int i = 1; i < 4; i++) {
            long due = Pk232Link.IDLE_WATCH_ARM_MS + (long) i * Pk232Link.CYCLE_MS;
            double late = (polls.get(i) - start) / 1e6 - due;
            assertTrue(late > -20 && late < 300, "poll " + i + " " + late + " ms late");
        }
        assertEquals(List.of("idle watchdog", "idle watchdog", "idle watchdog"), notes);

        tnc(0x4F, "OPPG3S2000");
        Thread.sleep(Pk232Link.CYCLE_MS + 300);
        assertEquals(4, polls.size(), "stops as ISS");
    }

    @Test
    void theCycleIsLongerOnLongPathAndStopsWithTheLink() throws Exception {
        link();
        tnc(0x50, "CONNECTED to N0BBB via LONGPATH\r\n");
        tnc(0x50, "3");
        Thread.sleep(Pk232Link.IDLE_WATCH_ARM_MS + Pk232Link.CYCLE_MS + 50);
        assertEquals(1, polls.size(), "not yet, on long path");
        Thread.sleep(Pk232Link.LONGPATH_CYCLE_MS - Pk232Link.CYCLE_MS + 100);
        assertEquals(2, polls.size());
        tnc(0x50, "DISCONNECTED: N0BBB\r\n");
        Thread.sleep(Pk232Link.LONGPATH_CYCLE_MS + 200);
        assertEquals(2, polls.size());
    }

    // ---- the real TNCs

    /**
     * Every byte two real PK-232s sent, against what the program showed at the time, before any of this
     * was in a driver.
     */
    @Test
    void eventsMatchWhatTheProgramShowedInTheRecordings() throws IOException {
        int links = 0;
        int activities = 0;
        int roles = 0;
        List<Path> files;
        try (Stream<Path> found = Files.walk(Path.of("src/test/resources"))) {
            files = found.filter(f -> f.toString().matches(".*pk232-baseline.*-[AB]\\.txt")).toList();
        }
        for (Path file : files) {
            RecordingListener events = new RecordingListener();
            Pk232Link decoder = new Pk232Link(events, () -> {
            }, () -> {
            }, new DebugLog(folder), note -> {
            });
            HostFrameCodec.FrameParser parser = new HostFrameCodec.FrameParser();
            List<String> shownLinks = new ArrayList<>();
            List<String> shownActivity = new ArrayList<>();
            List<String> shownRoles = new ArrayList<>();
            for (String line : Files.readAllLines(file)) {
                String[] part = line.split(" ", 3);
                if (part.length < 3) {
                    continue;
                }
                if (part[1].equals("RX")) {
                    byte[] bytes = HexFormat.ofDelimiter(" ").parseHex(part[2]);
                    for (HostFrameCodec.Frame frame : parser.feed(bytes, 0, bytes.length)) {
                        decoder.hostEvent(HostEvent.of(HostFrameCodec.classifyCtl(frame.ctl), frame));
                    }
                } else if (part[2].startsWith("opened: PtR ARQ")) {
                    shownLinks.add("up " + part[2].split(" \u2014 ", 2)[1]);
                } else if (part[2].matches("opened: \\S+ \u2014 ARQ \u2014 .*")) {
                    shownLinks.add("up " + part[2].split(" ")[1]);
                } else if (part[2].contains("notice: ARQ ended \u2014 ")) {
                    shownLinks.add("down " + part[2].split(" \u2014 ", 2)[1].replaceAll("\\.$", ""));
                } else if (part[2].contains("linkStatus: ")) {
                    shownActivity.add(part[2].split(": ", 2)[1]);
                } else if (part[2].matches(".*role: .*(ISS|IRS).*")) {
                    shownRoles.add(part[2].contains("ISS") ? "ISS" : "IRS");
                }
            }
            decoder.stop();
            assertEquals(shownLinks, firstEndOfEachLink(events.only("up", "down")), file.toString());
            assertAppearsIn(events.states.stream().map(LinkState::activity).filter(a -> a != null)
                    .map(Pk232LinkTest::chip).toList(), withoutWindowStates(shownActivity), file);
            assertAppearsIn(events.states.stream().map(LinkState::role).filter(r -> r != null)
                    .map(Role::name).toList(), shownRoles, file);
            links += shownLinks.size();
            activities += shownActivity.size();
            roles += shownRoles.size();
        }
        assertTrue(files.size() > 150 && links > 150 && activities > 400 && roles > 60,
                files.size() + " files, " + links + " links, " + activities + " activities, " + roles + " roles");
    }

    /** The window shows only the first end of a link, and nothing for an end without one. */
    private static List<String> firstEndOfEachLink(List<String> events) {
        List<String> out = new ArrayList<>();
        boolean up = false;
        for (String event : events) {
            boolean starts = event.startsWith("up");
            if (starts != up) {
                out.add(event);
                up = starts;
            }
        }
        return out;
    }

    /**
     * STANDBY, INACTIVE and DEAD also come from the window itself, and a window that opens repeats the
     * last known activity.
     */
    private static List<String> withoutWindowStates(List<String> shown) {
        List<String> out = new ArrayList<>();
        for (String s : shown) {
            if (!List.of("STANDBY", "INACTIVE", "DEAD").contains(s) && (out.isEmpty() || !out.getLast().equals(s))) {
                out.add(s);
            }
        }
        return out;
    }

    private static String chip(Activity activity) {
        return Map.of(Activity.CHANGEOVER, "CHO", Activity.REQUEST, "RQ").getOrDefault(activity, activity.name());
    }

    private static void assertAppearsIn(List<String> events, List<String> shown, Path file) {
        int at = 0;
        for (String event : events) {
            if (at < shown.size() && shown.get(at).equals(event)) {
                at++;
            }
        }
        assertEquals(shown.size(), at, file + ": shown " + shown + ", events " + events);
    }
}
