package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.testrig.Rig.Setup;
import com.pactorratt.alpha.testrig.Scenarios.Scenario;
import com.pactorratt.alpha.testrig.Station.State;

import java.io.IOException;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What the other scenarios do one at a time and in a fixed order, in a random mix for as long as wanted. After each move both
 * stations have to agree on who sends, and each text has to arrive whole, once and in order, unless something was done that
 * may lose it. {@code -Minutes 60 -Seed 7} of {@code testStations.ps1} sets how long, and which mix.
 */
final class WanderScenario {

    static final Scenario WANDER = new Scenario("wander",
            "A random mix of calls, text both ways, changeovers, FEC and endings", WanderScenario::run);

    private static final String NOBODY = "N0ZZZ";
    private static final Pattern TAG = Pattern.compile("<([AB]\\d+):");
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyzeeeeetttaaooiinn0123456789    .,?/-+=()";

    /** One line of text, and whether it has to arrive. */
    static final class Line {
        final String tag;
        final String text;
        private final Pattern shown;
        boolean mayGetLost;

        Line(String tag, String text) {
            this.tag = tag;
            this.text = text;
            // A PK-232 breaks a line after 71 characters (ACRRTTY), mostly in the place of a space.
            this.shown = Pattern.compile(text.chars()
                    .mapToObj(c -> c == ' ' ? "(?: \\n?|\\n)" : Pattern.quote(String.valueOf((char) c)) + "\\n?")
                    .collect(Collectors.joining()));
        }

        /** @return where it is in what a window shows, or -1 */
        int in(String transcript, int from) {
            Matcher found = shown.matcher(transcript);
            return from <= transcript.length() && found.find(from) ? found.start() : -1;
        }

        boolean isIn(String transcript) {
            return in(transcript, 0) >= 0;
        }
    }

    private final Rig r;
    private final Random dice;
    /** What was done since the round began, to tell a failure by. */
    private final List<String> moves = new ArrayList<>();
    /** What each station sent in this link, in order. */
    private final List<Line> fromA = new ArrayList<>();
    private final List<Line> fromB = new ArrayList<>();
    private int lines;
    private int links;

    private WanderScenario(Rig r, Random dice) {
        this.r = r;
        this.dice = dice;
    }

    private static void run(Rig r) throws IOException {
        long seed = Long.getLong("ptr.testrig.seed", System.nanoTime() / 1000 % 1_000_000);
        long end = System.nanoTime() + Integer.getInteger("ptr.testrig.minutes", 30) * 60_000_000_000L;
        System.out.println("      seed " + seed);
        WanderScenario wander = new WanderScenario(r, new Random(seed));
        List<String> problems = new ArrayList<>();
        int rounds = 0;
        while (System.nanoTime() < end) {
            rounds++;
            wander.moves.clear();
            String began = LocalTime.now().truncatedTo(ChronoUnit.SECONDS).toString();
            try {
                r.ready(Setup.PLAIN);
                wander.round();
                System.out.println("      " + began + " round " + rounds + ": " + String.join(", ", wander.moves));
            } catch (Station.Failed e) {
                problems.add("round " + rounds);
                System.out.println("      " + began + " round " + rounds + " FAILED at "
                        + LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + ": " + e.getMessage()
                        + "\n         after " + String.join(", ", wander.moves));
                r.recover();
            }
        }
        System.out.println("      " + rounds + " rounds, " + wander.links + " links, " + wander.lines + " lines of text");
        Rig.check(problems.isEmpty(), problems.size() + " of " + rounds + " rounds failed, seed " + seed + ": " + problems);
    }

    private void round() {
        for (Station s : List.of(r.a, r.b)) {
            if (dice.nextBoolean()) {
                move(s.name + " listens");
                r.listen(s, true);
            }
        }
        int what = dice.nextInt(10);
        if (what == 0) {
            cancelledCall(any());
        } else if (what == 1) {
            Station s = any();
            move(s.name + " disconnects and connects its modem");
            r.disconnect(s);
            r.connect(s);
        } else if (what <= 4) {
            fec(any());
        }
        // Whatever came before, a link has to work right after it.
        link(any());
    }

    private Station any() {
        return dice.nextBoolean() ? r.a : r.b;
    }

    private Station other(Station s) {
        return s == r.a ? r.b : r.a;
    }

    private void move(String what) {
        moves.add(what);
    }

    // ---- without a link

    private void cancelledCall(Station s) {
        int after = 300 + dice.nextInt(r.secs(5_000, 9_000));
        move(s.name + " calls nobody for " + after + " ms");
        r.startCall(s, NOBODY);
        s.waitFor("Calling window", 10, state -> state.dialogs().contains("Calling"));
        Station.sleep(after);
        s.press("dialog:Calling", "Abort");
        s.waitFor("Calling window closed", 30, state -> !state.dialogs().contains("Calling"));
        s.waitFor("Begin ARQ again", 30, state -> state.button("main", "Call (ARQ)").startsWith("on"));
    }

    private void fec(Station from) {
        Station to = other(from);
        r.listen(from, true);
        r.listen(to, true);
        List<Line> sent = new ArrayList<>();
        for (int i = 1 + dice.nextInt(3); i > 0; i--) {
            sent.add(line(from));
        }
        boolean aborted = dice.nextInt(4) == 0;
        move(from.name + " sends " + sent.size() + " lines of FEC" + (aborted ? " and aborts" : ""));
        r.send(from, "fec", text(sent));
        from.waitFor("FEC on the air", 20, state -> state.flag("fecSending"));
        if (aborted) {
            Station.sleep(500 + dice.nextInt(5_000));
            // A short text may be out already.
            if (from.state().button("fec", "Abort").startsWith("on")) {
                r.abort(from, "fec");
            }
        }
        from.waitFor("end of FEC", r.secs(30, 300), state -> !state.flag("fecSending"));
        if (!aborted) {
            to.waitFor("the FEC text", r.secs(20, 60), state -> sent.stream()
                    .allMatch(line -> line.isIn(state.field("fec", "transcript"))));
        }
    }

    // ---- a link

    private void link(Station from) {
        fromA.clear();
        fromB.clear();
        links++;
        Station to = other(from);
        boolean listenedA = r.a.state().window("fec") != null;
        boolean listenedB = r.b.state().window("fec") != null;
        move(from.name + " calls " + to.name);
        r.startCall(from, to.call);
        from.waitFor("link", r.secs(10, 90), State::linked);
        to.waitFor("link", r.secs(10, 90), State::linked);
        Station iss = sends(from);
        // Most links are short, so that there are many. Some last ten minutes or more.
        for (int i = dice.nextInt(dice.nextInt(8) == 0 ? 50 : 9); i >= 0; i--) {
            iss = moveInLink(iss);
        }
        end(iss);
        r.waitForLinkEnd();
        arrived(r.a, fromB, r.secs(5, 20));
        arrived(r.b, fromA, r.secs(5, 20));
        for (Station s : List.of(r.a, r.b)) {
            boolean listened = s == r.a ? listenedA : listenedB;
            s.waitFor("Begin ARQ again", 30, state -> state.button("main", "Call (ARQ)").startsWith("on"));
            if (listened) {
                s.waitFor("Listen back on", 30, state -> state.json().get("mode").getAsString().equals("LISTEN"));
            }
        }
    }

    /** @return who sends afterwards */
    private Station moveInLink(Station iss) {
        Station irs = other(iss);
        switch (dice.nextInt(10)) {
            case 0, 1, 2 -> {
                say(iss);
                if (dice.nextBoolean()) {
                    allArrived(irs, from(iss));
                }
                return iss;
            }
            case 3 -> {
                move("while " + iss.name + " sends:");
                say(irs);
                return iss;
            }
            case 4 -> {
                say(iss);
                say(irs);
                changeover(iss, "Change over when sent");
            }
            case 5 -> {
                Line last = line(iss);
                from(iss).add(last);
                move(iss.name + " leaves a line in Compose");
                iss.type("arq", "compose", last.text);
                changeover(iss, "Change over when sent");
            }
            case 6 -> changeover(iss, "Canned changeover");
            case 7 -> {
                if (dice.nextBoolean()) {
                    say(iss);
                }
                losesWhatIsLeft(iss);
                changeover(iss, "Change over now!");
            }
            case 8 -> {
                losesWhatIsLeft(iss);
                changeover(irs, "Seize link");
            }
            default -> {
                // Both at once: each may win, but in the end they have to agree.
                // With nothing left to send, the changeover comes at once.
                allArrived(irs, from(iss));
                move("both at once:");
                press(iss, "Change over when sent");
                Station.sleep(dice.nextInt(2_500));
                if (irs.state().button("arq", "Seize link").startsWith("on")) {
                    press(irs, "Seize link");
                }
                return whoSends();
            }
        }
        sends(irs);
        if (dice.nextBoolean()) {
            allArrived(irs, from(iss));
        }
        return irs;
    }

    private void changeover(Station s, String button) {
        press(s, button);
    }

    private void press(Station s, String button) {
        s.waitFor("\"" + button + "\" to press", 20, state -> state.button("arq", button).startsWith("on"));
        move(s.name + " " + button);
        s.press("arq", button);
    }

    private void end(Station iss) {
        Station irs = other(iss);
        switch (dice.nextInt(8)) {
            case 0, 1 -> {
                say(iss);
                Line last = line(iss);
                from(iss).add(last);
                iss.type("arq", "compose", last.text);
                losesWhatIsLeft(irs);
                press(iss, "Disconnect when sent");
            }
            case 2 -> {
                losesWhatIsLeft(irs);
                press(iss, "Canned disconnect");
            }
            case 3, 4 -> {
                losesWhatIsLeft(iss);
                losesWhatIsLeft(irs);
                press(iss, "Disconnect now");
            }
            case 5 -> {
                losesWhatIsLeft(iss);
                losesWhatIsLeft(irs);
                press(any(), "Disconnect anyway");
            }
            case 6 -> {
                losesWhatIsLeft(iss);
                losesWhatIsLeft(irs);
                Station s = any();
                move(s.name + " closes the window");
                s.close("arq");
                s.waitFor("close question", 10, state -> state.dialogs().contains("Close connection"));
                s.press("dialog:Close connection", "Disconnect");
            }
            default -> {
                losesWhatIsLeft(iss);
                losesWhatIsLeft(irs);
                Station s = any();
                move(s.name + " aborts");
                r.abort(s, "arq");
            }
        }
    }

    // ---- text

    private List<Line> from(Station s) {
        return s == r.a ? fromA : fromB;
    }

    private Line line(Station s) {
        String tag = s.name + ++lines;
        StringBuilder text = new StringBuilder("<" + tag + ": ");
        for (int i = dice.nextInt(4) == 0 ? 60 + dice.nextInt(60) : dice.nextInt(40); i > 0; i--) {
            text.append(LETTERS.charAt(dice.nextInt(LETTERS.length())));
        }
        // Two slashes would be a command for a modem that takes them, and spaces at a line's end don't count.
        return new Line(tag, text.toString().replace("//", "/ ") + " :" + tag + ">");
    }

    private static String text(List<Line> all) {
        return all.stream().map(line -> line.text).collect(Collectors.joining("\n"));
    }

    private void say(Station s) {
        List<Line> said = new ArrayList<>();
        for (int i = 1 + dice.nextInt(dice.nextInt(12) == 0 ? 20 : 3); i > 0; i--) {
            said.add(line(s));
        }
        move(s.name + " says " + said.stream().map(line -> line.tag).collect(Collectors.joining(" ")));
        from(s).addAll(said);
        r.send(s, "arq", text(said));
    }

    private void losesWhatIsLeft(Station s) {
        String there = other(s).state().field("arq", "transcript");
        from(s).stream().filter(line -> !line.isIn(there)).forEach(line -> line.mayGetLost = true);
    }

    private void allArrived(Station to, List<Line> sent) {
        arrived(to, sent, r.secs(20, 300));
    }

    /** Whole, once and in order, and nothing from another link. */
    private void arrived(Station to, List<Line> sent, int seconds) {
        String got = to.waitFor("all text from the other station", seconds, state -> sent.stream()
                .allMatch(line -> line.mayGetLost || line.isIn(state.field("arq", "transcript"))))
                .field("arq", "transcript");
        int last = -1;
        for (Line line : sent) {
            int at = line.in(got, 0);
            if (at >= 0) {
                Rig.check(at > last, to.name + " got " + line.tag + " too early");
                Rig.check(line.in(got, at + 1) < 0, to.name + " got " + line.tag + " twice");
                last = at;
            }
        }
        Set<String> known = new HashSet<>();
        fromA.forEach(line -> known.add(line.tag));
        fromB.forEach(line -> known.add(line.tag));
        for (Matcher tag = TAG.matcher(got); tag.find(); ) {
            Rig.check(known.contains(tag.group(1)), to.name + " got " + tag.group(1) + ", which is from before this link");
        }
    }

    // ---- who sends

    /** Whoever it is. */
    private Station whoSends() {
        return sends(null);
    }

    /** Both have to say the same for a while. @param wanted null for either */
    private Station sends(Station wanted) {
        long limit = System.nanoTime() + r.secs(20, 200) * 1_000_000_000L;
        long since = 0;
        Station found = null;
        while (System.nanoTime() < limit) {
            State a = r.a.state();
            State b = r.b.state();
            Station now = a.iss() && b.irs() ? r.a : a.irs() && b.iss() ? r.b : null;
            if (now == null || now != found || wanted != null && now != wanted) {
                found = now;
                since = System.nanoTime();
            } else if (System.nanoTime() - since > r.secs(1, wanted == null ? 8 : 3) * 1_000_000_000L) {
                return now;
            }
            Station.sleep(100);
        }
        throw new Station.Failed((wanted == null ? "they don't agree on who sends" : wanted.name + " doesn't get to send") + ". A: " + shown(r.a) + ". B: " + shown(r.b));
    }

    private static String shown(Station s) {
        State state = s.state();
        return (state.iss() ? "ISS" : state.irs() ? "IRS" : state.linked() ? "no role" : "no link") + ", "
                + state.field("arq", "linkStatus") + ", " + state.field("arq", "notice");
    }
}
