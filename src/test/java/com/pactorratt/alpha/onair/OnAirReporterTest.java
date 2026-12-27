package com.pactorratt.alpha.onair;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The rules in {@code docs/On_Air_Reports_Plan.md}, on a clock of its own. */
class OnAirReporterTest {

    private static final long MINUTE = 60_000;

    private static final class Clock implements OnAirReporter.Timers {
        private record Alarm(long at, Runnable what) {
        }

        private long now = 1_000;
        private final List<Alarm> alarms = new ArrayList<>();

        @Override
        public long nowMs() {
            return now;
        }

        @Override
        public Runnable after(long ms, Runnable what) {
            Alarm alarm = new Alarm(now + ms, what);
            alarms.add(alarm);
            return () -> alarms.removeIf(other -> other == alarm);
        }

        void pass(long ms) {
            long end = now + ms;
            while (true) {
                Alarm next = alarms.stream().filter(a -> a.at <= end).min(Comparator.comparingLong(Alarm::at)).orElse(null);
                if (next == null) {
                    now = end;
                    return;
                }
                alarms.remove(next);
                now = next.at;
                next.what.run();
            }
        }
    }

    private final Clock clock = new Clock();
    private final List<String> sent = new ArrayList<>();
    /** What the station does, or null while it isn't on the air. */
    private String doing = "Listening";
    private String dial = "14088";
    private final OnAirReporter reporter = new OnAirReporter(this::station,
            report -> sent.add((clock.now - 1_000) / 1000 + " " + report.activity() + " " + report.centerKhz()), clock);

    private OnAirReport station() {
        return doing == null ? null : new OnAirReport("KJ7RBS", "7qK2m9Xa",
                OnAirReport.centerKhz(new com.pactorratt.alpha.radio.Frequency(new java.math.BigDecimal(dial)), 1500),
                doing, "", "DN22rn", 3, "PTC-II", "test", false);
    }

    private void tune(String to) {
        dial = to;
        reporter.retuned();
    }

    /** Checks what was sent since the last time, as seconds, activity and center. */
    private void expect(String... reports) {
        assertEquals(List.of(reports), sent);
        sent.clear();
    }

    private void onTheAir() {
        reporter.changed();
        clock.pass(5_000);
        expect("5 Listening 14089.5");
    }

    @Test
    void reportsEveryFiveMinutes() {
        onTheAir();
        clock.pass(11 * MINUTE);
        expect("305 Listening 14089.5", "605 Listening 14089.5");
    }

    @Test
    void scrollingIsOneReport() {
        onTheAir();
        for (int i = 1; i <= 20; i++) {
            clock.pass(1_000);
            tune("140" + (50 + i));
        }
        expect();
        clock.pass(4_999);
        expect();
        clock.pass(1);
        expect("30 Listening 14071.5");
        clock.pass(5 * MINUTE - 1);
        expect();
        clock.pass(1);
        expect("330 Listening 14071.5");
    }

    @Test
    void nothingGoesOutWhenAllIsAsBefore() {
        onTheAir();
        tune("14050");
        clock.pass(1_000);
        tune("14088");
        clock.pass(5_000);
        expect();
    }

    /** Without this, someone who is scrolling when the 5 minutes are over would drop off the list. */
    @Test
    void theFiveMinutesWaitForAChangeAndThenCountAnyway() {
        onTheAir();
        clock.pass(5 * MINUTE - 2_000);
        tune("14050");
        tune("14088");
        clock.pass(4_999);
        expect();
        clock.pass(1);
        expect("308 Listening 14089.5");
    }

    @Test
    void aCqGoesOutAtOnceWithTheNewFrequency() {
        onTheAir();
        tune("14050");
        clock.pass(1_000);
        doing = "FEC";
        reporter.cqSent();
        expect("6 CQ 14051.5");
        doing = "Listening";
        reporter.passed();
        clock.pass(5 * MINUTE - 1);
        expect();
        clock.pass(1);
        expect("306 Listening 14051.5");
        clock.pass(5 * MINUTE);
        expect("606 Listening 14051.5");
    }

    @Test
    void aCqIsOverAfterFiveMinutesAlsoWithAReportInBetween() {
        onTheAir();
        reporter.cqSent();
        clock.pass(2 * MINUTE);
        doing = "Idle";
        reporter.changed();
        clock.pass(5_000);
        expect("5 CQ 14089.5");
        clock.pass(3 * MINUTE);
        expect("305 Idle 14089.5");
    }

    @Test
    void aSecondCqStartsTheFiveMinutesAgain() {
        onTheAir();
        reporter.cqSent();
        clock.pass(4 * MINUTE);
        reporter.cqSent();
        clock.pass(4 * MINUTE);
        expect("5 CQ 14089.5", "245 CQ 14089.5");
        clock.pass(MINUTE);
        expect("545 Listening 14089.5");
    }

    @Test
    void aLinkEndsTheCq() {
        onTheAir();
        reporter.cqSent();
        clock.pass(30_000);
        doing = "QSO with W1AW";
        reporter.linkStarted();
        clock.pass(5_000);
        expect("5 CQ 14089.5", "40 QSO with W1AW 14089.5");
        doing = "Listening";
        reporter.changed();
        clock.pass(5_000);
        expect("45 Listening 14089.5");
    }

    @Test
    void aNewFrequencyEndsTheCq() {
        onTheAir();
        reporter.cqSent();
        clock.pass(30_000);
        tune("7100");
        clock.pass(5_000);
        expect("5 CQ 14089.5", "40 Listening 7101.5");
    }

    /** A call or an FEC send isn't reported, but when the list has one, it goes away in time. */
    @Test
    void whatPassesIsOnlyReportedByChance() {
        onTheAir();
        doing = "Calling W1AW";
        clock.pass(20_000);
        doing = "Listening";
        reporter.passed();
        clock.pass(20_000);
        expect();

        clock.pass(4 * MINUTE);
        doing = "Calling W1AW";
        clock.pass(MINUTE);
        expect("305 Calling W1AW 14089.5");
        doing = "Listening";
        reporter.passed();
        clock.pass(5_000);
        expect("350 Listening 14089.5");
    }

    @Test
    void lettingTheModemGoIsQrt() {
        onTheAir();
        clock.pass(MINUTE);
        doing = null;
        reporter.changed();
        clock.pass(4_999);
        expect();
        clock.pass(1);
        expect("70 QRT 14089.5");
        clock.pass(20 * MINUTE);
        expect();
        // Back again.
        doing = "Idle";
        reporter.changed();
        clock.pass(5_000);
        expect("1275 Idle 14089.5");
    }

    @Test
    void aQuickReconnectIsNoQrt() {
        onTheAir();
        doing = null;
        reporter.changed();
        clock.pass(4_000);
        doing = "Listening";
        reporter.changed();
        clock.pass(5_000);
        expect();
    }

    @Test
    void closingIsQrtAtOnceAndTheEnd() {
        onTheAir();
        doing = null;
        reporter.changed();
        reporter.close();
        expect("5 QRT 14089.5");
        doing = "Listening";
        reporter.changed();
        reporter.cqSent();
        reporter.quit();
        clock.pass(20 * MINUTE);
        expect();
    }

    @Test
    void whoWasNeverOnTheAirSendsNothing() {
        doing = null;
        reporter.changed();
        clock.pass(5_000);
        reporter.cqSent();
        reporter.passed();
        reporter.linkStarted();
        clock.pass(20 * MINUTE);
        reporter.quit();
        reporter.close();
        expect();
        assertEquals(List.of(), clock.alarms);
    }
}
