package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.testrig.Rig.Setup;
import com.pactorratt.alpha.testrig.Scenarios.Scenario;
import com.pactorratt.alpha.testrig.Station.State;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * One station hands over and the other takes the link, at nearly the same moment. A modem can keep its changeover then, and
 * hand the link straight back the next time (found on a PTC-II and a PTC-IIe on 2026-12-30). {@code -Minutes} sets how long.
 */
final class ClashScenario {

    static final Scenario CLASH = new Scenario("clash",
            "CHO at one station and Seize at the other, from the same moment to 3 s apart", ClashScenario::run);

    private static final int STEP_MS = 300;
    private static final int LATEST_MS = 3_000;

    private ClashScenario() {
    }

    private static void run(Rig r) throws IOException {
        long end = System.nanoTime() + Integer.getInteger("ptr.testrig.minutes", 10) * 60_000_000_000L;
        r.ready(Setup.PLAIN);
        r.link(r.a, r.b);
        List<String> problems = new ArrayList<>();
        int times = 0;
        for (; System.nanoTime() < end; times++) {
            int after = times / 4 * STEP_MS % (LATEST_MS + STEP_MS);
            Station gives = times % 2 == 0 ? r.a : r.b;
            Station takes = gives == r.a ? r.b : r.a;
            String text = "TEXT " + times + " BEFORE IT";
            boolean withText = times % 4 > 1;
            String what = gives.name + " CHO" + (withText ? " with text" : "") + ", " + takes.name + " Seize after " + after + " ms";
            try {
                if (who(r, r.secs(20, 200), 1) == takes) {
                    press(takes, "Change over when sent");
                    gives.waitFor("its turn", r.secs(20, 90), State::iss);
                }
                if (withText) {
                    gives.type("arq", "compose", text);
                }
                press(gives, "Change over when sent");
                Station.sleep(after);
                if (takes.state().button("arq", "Seize link").startsWith("on")) {
                    takes.press("arq", "Seize link");
                } else {
                    what += ", too late for that";
                }
                Station has = who(r, r.secs(20, 200), r.secs(1, 5));
                boolean cutOff = has == takes && withText && !shows(takes.state(), text);
                what += ": " + has.name + " sends" + (cutOff ? ", text cut off" : "");
                Station next = has == r.a ? r.b : r.a;
                press(has, "Change over when sent");
                next.waitFor("its turn", r.secs(20, 90), State::iss);
                // With its text cut off, it sends the rest and then hands over, as asked.
                if (!cutOff) {
                    Station stays = who(r, r.secs(20, 90), r.secs(2, 8));
                    Rig.check(stays == next, "the link went straight back to " + stays.name);
                }
                if (withText) {
                    takes.waitFor("the text", r.secs(20, 90), s -> shows(s, text));
                }
                System.out.println("      " + what);
            } catch (Station.Failed e) {
                problems.add(what);
                System.out.println("      " + what + " FAILED: " + e.getMessage());
                if (!r.a.state().linked() || !r.b.state().linked()) {
                    r.recover();
                    r.ready(Setup.PLAIN);
                    r.link(r.a, r.b);
                }
            }
        }
        System.out.println("      " + times + " times");
        r.hangUp(who(r, r.secs(20, 200), 1));
        Rig.check(problems.isEmpty(), problems.size() + " of " + times + " failed: " + problems);
    }

    /**
     * At a slow speed the text comes in pieces, and the link can be taken in the middle. The window starts a new line for the
     * station's own text then, so the rest is on the next one.
     */
    private static boolean shows(State state, String text) {
        return state.field("arq", "transcript").replace("\n", "").contains(text);
    }

    private static void press(Station s, String button) {
        s.waitFor("\"" + button + "\" to press", 60, state -> state.button("arq", button).startsWith("on"));
        s.press("arq", button);
    }

    /** Who both say sends, and for how long they have to. */
    private static Station who(Rig r, int limitSeconds, int seconds) {
        long limit = System.nanoTime() + limitSeconds * 1_000_000_000L;
        long since = 0;
        Station found = null;
        while (System.nanoTime() < limit) {
            State a = r.a.state();
            State b = r.b.state();
            Station now = a.iss() && b.irs() ? r.a : a.irs() && b.iss() ? r.b : null;
            if (now == null || now != found) {
                found = now;
                since = System.nanoTime();
            } else if (System.nanoTime() - since > seconds * 1_000_000_000L) {
                return now;
            }
            Station.sleep(100);
        }
        throw new Station.Failed("they don't agree on who sends. A: " + r.a.state().field("arq", "linkStatus")
                + ". B: " + r.b.state().field("arq", "linkStatus"));
    }
}
