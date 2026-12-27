package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.testrig.ReportCatcher.Answer;
import com.pactorratt.alpha.testrig.ReportCatcher.Got;
import com.pactorratt.alpha.testrig.Rig.Kind;
import com.pactorratt.alpha.testrig.Scenarios.Scenario;

import java.math.BigDecimal;
import java.util.List;

/**
 * On-air reports from both stations, to a server on this PC. The rules are in {@code docs/On_Air_Reports_Plan.md}. Run
 * only when named, because they need reports on, and the recordings are from stations that have them off.
 */
final class OnAirScenarios {

    /** 5 seconds, and what the PC takes on top. */
    private static final int SETTLED = 8;
    /** Long enough to see that nothing more comes. */
    private static final int NOTHING_MORE = 7;

    private static final List<Scenario> ALL = List.of(
            new Scenario("on-air-listening", "Listen on and off, and both within 5 seconds", r -> {
                steady(r);
                long pressed = nowMs();
                r.listen(r.a, true);
                Got report = r.reports.expect(r.a, "Listening", SETTLED);
                Rig.check(report.atMs() - pressed >= 5_000, "it came after " + (report.atMs() - pressed) + " ms, not 5 s");
                r.listen(r.a, false);
                r.reports.expect(r.a, "Idle", SETTLED);
                r.a.press("main", "FEC/Monitor");
                r.a.waitFor("FEC window", 4, s -> s.window("fec") != null);
                r.a.close("fec");
                r.reports.quiet(NOTHING_MORE);
            }),
            new Scenario("on-air-frequency", "20 changes in 4 seconds are one report", r -> {
                steady(r);
                for (int i = 1; i <= 20; i++) {
                    r.a.tune("14" + (100 + i));
                    Station.sleep(200);
                }
                Got report = r.reports.expect(r.a, "Idle", SETTLED);
                checkCenter(r.modemA, "14120", report);
                r.reports.quiet(NOTHING_MORE);
            }),
            new Scenario("on-air-cq", "A CQ at once, still there when it is over, and gone with a new frequency", r -> {
                r.listen(r.a, true);
                steady(r);
                r.a.press("fec", "CQ");
                r.reports.expect(r.a, "CQ", r.secs(3, 15));
                Scenarios.fecDone(r);
                r.reports.quiet(NOTHING_MORE);
                r.a.tune("14099");
                checkCenter(r.modemA, "14099", r.reports.expect(r.a, "Listening", SETTLED));
            }),
            new Scenario("on-air-status", "The status text: set, unchanged, during a link, in a QRT, and emptied", r -> {
                steady(r);
                long pressed = nowMs();
                r.a.enter("main", "onAirStatus", " <100W>, dipole \u00e9! ");
                Got report = r.reports.expect(r.a, "Idle", SETTLED);
                Rig.check(report.atMs() - pressed >= 5_000, "it came after " + (report.atMs() - pressed) + " ms, not 5 s");
                checkStatus("100W, dipole !", report);
                r.a.enter("main", "onAirStatus", "100W, dipole !");
                r.reports.quiet(NOTHING_MORE);
                r.link(r.a, r.b);
                checkStatus("100W, dipole !", r.reports.expect(r.a, "QSO with " + r.b.call, SETTLED));
                checkStatus("", r.reports.expect(r.b, "QSO with " + r.a.call, SETTLED));
                r.a.enter("main", "onAirStatus", "Back at 20:00Z");
                checkStatus("Back at 20:00Z", r.reports.expect(r.a, "QSO with " + r.b.call, SETTLED));
                r.hangUp(r.a);
                bothIdle(r);
                r.disconnect(r.a);
                checkStatus("Back at 20:00Z", r.reports.expect(r.a, "QRT", SETTLED));
                r.connect(r.a);
                checkStatus("Back at 20:00Z", r.reports.expect(r.a, "Idle", SETTLED));
                r.a.enter("main", "onAirStatus", "");
                checkStatus("", r.reports.expect(r.a, "Idle", SETTLED));
            }),
            new Scenario("on-air-quiet", "FEC, a call without an answer and a cancelled call aren't reported", r -> {
                r.listen(r.a, true);
                steady(r);
                r.send(r.a, "fec", "not a CQ");
                r.a.press("fec", "Send FEC");
                r.a.waitFor("FEC on the air", 20, s -> s.flag("fecSending"));
                Scenarios.fecDone(r);
                Scenarios.noAnswer(r, true);
                Scenarios.cancelCall(r, true);
                r.reports.quiet(NOTHING_MORE);
            }),
            new Scenario("on-air-link", "A calls B and disconnects, then B calls A and A aborts", r -> {
                steady(r);
                r.link(r.a, r.b);
                bothLinked(r);
                r.hangUp(r.a);
                bothIdle(r);
                r.closeFinishedLinks(r.a);
                r.closeFinishedLinks(r.b);
                r.link(r.b, r.a);
                bothLinked(r);
                r.abort(r.a, "arq");
                r.waitForLinkEnd();
                bothIdle(r);
                r.reports.quiet(NOTHING_MORE);
            }),
            new Scenario("on-air-qrt", "The modem disconnected and connected again, and the program closed", r -> {
                steady(r);
                r.disconnect(r.a);
                r.reports.expect(r.a, "QRT", SETTLED);
                r.connect(r.a);
                r.reports.expect(r.a, "Idle", SETTLED);
                Rig.check(r.b.exit(), "B had to be stopped by force");
                r.reports.expect(r.b, "QRT", 1);
                r.reports.quiet(NOTHING_MORE);
            }),
            new Scenario("on-air-exit-linked", "Exit during a link", r -> {
                steady(r);
                r.link(r.a, r.b);
                bothLinked(r);
                Scenarios.exitAndDisconnect(r);
                r.reports.expect(r.a, "QRT", 1);
                r.reports.expect(r.b, "Idle", SETTLED);
                r.reports.quiet(NOTHING_MORE);
            }),
            new Scenario("on-air-settings", "Reports turned off and on in Program settings", r -> {
                steady(r);
                tickReports(r);
                r.reports.expect(r.a, "QRT", 2);
                r.a.tune("14098");
                r.reports.quiet(NOTHING_MORE);
                tickReports(r);
                checkCenter(r.modemA, "14098", r.reports.expect(r.a, "Idle", SETTLED));
            }),
            new Scenario("on-air-server-down", "A server that refuses, then one that never answers", r -> {
                steady(r);
                try {
                    r.reports.answer(Answer.REFUSE);
                    r.link(r.a, r.b);
                    bothLinked(r);
                    r.reports.answer(Answer.NEVER);
                    r.a.tune("14097");
                    r.reports.expect(r.a, "QSO with " + r.b.call, SETTLED);
                    r.send(r.a, "arq", "the chat goes on");
                    r.waitForText(r.b, "arq", "the chat goes on");
                    r.hangUp(r.a);
                    Rig.check(r.a.state().dialogs().isEmpty(), "a dialog is open: " + r.a.state().dialogs());
                    long exit = nowMs();
                    Rig.check(r.a.exit(), "A had to be stopped by force");
                    // 3 s for the last report, and 6 for the modem at the same time.
                    Rig.check(nowMs() - exit < 10_000, "closing took " + (nowMs() - exit) + " ms");
                } finally {
                    r.reports.answer(Answer.NORMAL);
                }
                Station.sleep(SETTLED * 1000L);
                r.reports.clear();
                r.b.tune("14096");
                r.reports.expect(r.b, "Idle", 20);
            }),
            new Scenario("on-air-tones", "Each TONES setting, changed while connected, and a link with it", r -> {
                double[] middles = {1.3, 2.2, 0, 1.3, 1.5, 1.7};
                steady(r);
                String dial = "14095";
                r.a.tune(dial);
                r.b.tune(dial);
                r.reports.expect(r.a, "Idle", SETTLED);
                r.reports.expect(r.b, "Idle", SETTLED);
                try {
                    for (int tones : new int[] {0, 1, 3, 4, 5}) {
                        for (Station s : List.of(r.a, r.b)) {
                            s.parameter("TONES", "" + tones);
                        }
                        String wanted = new BigDecimal(dial).add(BigDecimal.valueOf(middles[tones])).toString();
                        // 0 and 3 have the same middle, but the level can be another one.
                        Station.sleep(SETTLED * 1000L);
                        for (Station s : List.of(r.a, r.b)) {
                            Got report = r.reports.latest(s);
                            Rig.check(report != null && report.center().equals(wanted) && (tones > 2 || report.level() <= 2),
                                    s.name + " with TONES " + tones + " should report " + wanted + ", not " + report);
                        }
                        r.reports.clear();
                        r.link(r.a, r.b);
                        bothLinked(r);
                        r.hangUp(r.a);
                        bothIdle(r);
                        r.closeFinishedLinks(r.a);
                        r.closeFinishedLinks(r.b);
                    }
                } finally {
                    r.a.parameter("TONES", null);
                    r.b.parameter("TONES", null);
                }
            }),
            new Scenario("five-minutes-link", "A report every 5 minutes during a link, with text both ways", r -> {
                steady(r);
                r.link(r.a, r.b);
                bothLinked(r);
                for (int i = 1; i <= 4; i++) {
                    r.send(r.a, "arq", "minute " + i);
                    r.waitForText(r.b, "arq", "minute " + i);
                    Station.sleep(45_000);
                }
                onTime(r.reports.expectPeriodic(r.a, "QSO with " + r.b.call));
                onTime(r.reports.expectPeriodic(r.b, "QSO with " + r.a.call));
                r.hangUp(r.a);
                bothIdle(r);
            }),
            new Scenario("five-minutes-cq", "A CQ is gone after 5 minutes", r -> {
                r.listen(r.a, true);
                steady(r);
                r.a.press("fec", "CQ");
                r.reports.expect(r.a, "CQ", r.secs(3, 15));
                onTime(r.reports.expectPeriodic(r.a, "Listening"));
                r.reports.quiet(NOTHING_MORE);
            })
    );

    private OnAirScenarios() {
    }

    static List<Scenario> all(Kind modemA, Kind modemB) {
        boolean tones = hasTones(modemA) && hasTones(modemB);
        return ALL.stream().filter(s -> tones || !s.name().equals("on-air-tones"))
                .filter(s -> modemA.type.fec().any() || !s.name().matches(".*-(cq|quiet)")).toList();
    }

    static boolean isOne(Scenario scenario) {
        return ALL.contains(scenario);
    }

    /** The SCS way: one number that picks a pair. */
    private static boolean hasTones(Kind modem) {
        return !modem.isAea() && !modem.id.equals("dxp38");
    }

    private static long nowMs() {
        return System.nanoTime() / 1_000_000;
    }

    /** Both have just reported, so none is due for 5 minutes, and what they say is known. */
    private static void steady(Rig r) {
        // Whatever getting ready has changed.
        Station.sleep(SETTLED * 1000L);
        r.reports.clear();
        String dial = r.nextDial();
        for (Station s : List.of(r.a, r.b)) {
            s.tune(dial);
        }
        for (Station s : List.of(r.a, r.b)) {
            boolean listening = s.state().window("fec") != null;
            checkCenter(s == r.a ? r.modemA : r.modemB, dial,
                    r.reports.expect(s, listening ? "Listening" : "Idle", SETTLED));
        }
    }

    private static void bothLinked(Rig r) {
        r.reports.expect(r.a, "QSO with " + r.b.call, SETTLED);
        r.reports.expect(r.b, "QSO with " + r.a.call, SETTLED);
    }

    private static void bothIdle(Rig r) {
        r.reports.expect(r.a, "Idle", SETTLED);
        r.reports.expect(r.b, "Idle", SETTLED);
    }

    /** The checkbox on A, and Save. The grid square is still there from before. */
    private static void tickReports(Rig r) {
        r.a.menu("Settings", "Program\u2026");
        r.a.waitFor("Program settings", 10, s -> s.dialogs().contains("Settings \u2014 Program"));
        r.a.press("dialog:Settings", "Enable on-air reports");
        r.a.press("dialog:Settings", "Save");
        r.a.waitFor("Program settings closed", 10, s -> s.dialogs().isEmpty());
    }

    /** And its modem. The center is known for a PK-232. The others can be set to anything, so only that it can be right. */
    private static void checkCenter(Kind modem, String dial, Got report) {
        Rig.check(report.modem().equals(modem.type.folder()), report.call() + " has a " + modem.type.folder() + " and reported " + report.modem());
        BigDecimal above = new BigDecimal(report.center()).subtract(new BigDecimal(dial));
        Rig.check(modem == Kind.PK232 ? above.compareTo(new BigDecimal("2.21")) == 0 && report.level() == 1
                        : above.doubleValue() >= 0.3 && above.doubleValue() <= 3,
                "with " + dial + " on the dial, " + report.call() + " reported " + report.center());
    }

    private static void checkStatus(String wanted, Got report) {
        Rig.check(report.status().equals(wanted), report.call() + " should have the status \"" + wanted + "\", not \"" + report.status() + "\"");
    }

    private static void onTime(Got report) {
        Rig.check(report.gapMs() >= ReportCatcher.PERIOD_MS - 500 && report.gapMs() < ReportCatcher.PERIOD_MS + 3_000,
                "the next one came after " + report.gapMs() + " ms");
    }
}
