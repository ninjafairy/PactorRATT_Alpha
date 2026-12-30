package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.testrig.Rig.Kind;
import com.pactorratt.alpha.testrig.Rig.Setup;
import com.pactorratt.alpha.testrig.Rig.Steps;
import com.pactorratt.alpha.testrig.Station.State;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Everything the program does with a modem that a later change must not break. The first list was made for the PK-232. Each starts with both stations
 * connected and idle. Names are the capture file names, so renaming one drops its baseline.
 */
final class Scenarios {

    record Scenario(String name, String about, Setup setup, Steps steps) {
        Scenario(String name, String about, Steps steps) {
            this(name, about, Setup.PLAIN, steps);
        }
    }

    /** Longer than one 330-character block. */
    private static final String LONG_TEXT = ("The quick brown fox jumps over the lazy dog 0123456789.\n").repeat(12)
            + "Cafe with accents: caf\u00e9 \u00fcber 20\u00b0\nEND OF LONG TEXT";
    private static final String NOBODY = "N0ZZZ";

    static final List<Scenario> ALL = List.of(
            // ---- the TNC connection
            new Scenario("connect", "Disconnect from the TNC menu, then connect", r -> {
                r.disconnect(r.a);
                r.connect(r.a);
                r.settle(r.a);
            }),
            new Scenario("connect-init-lines", "Host commands in init.ini, and XMIT enable on launch",
                    new Setup("HP N\nEA N\n", true, false), r -> {
                r.disconnect(r.a);
                r.connect(r.a);
                r.settle(r.a);
            }),
            new Scenario("connect-cancel", "Disconnect while still connecting", r -> {
                r.disconnect(r.a);
                r.pressConnect(r.a);
                Station.sleep(400);
                r.disconnect(r.a);
                r.a.expect("no dialog after cancelling", s -> s.dialogs().isEmpty());
                r.connect(r.a);
                r.settle(r.a);
            }),
            new Scenario("connect-first-time", "First connect with a TNC: the PD bug check runs by itself", r -> {
                try {
                    r.connectForTheFirstTime(r.a);
                    r.a.expect("FEC with three choices, or with Custom", s -> s.button("fec", "Fast").startsWith("on")
                            != s.button("fec", "Change\u2026").startsWith("on"));
                    r.listen(r.a, false);
                    r.disconnect(r.a);
                    r.connect(r.a);
                    r.a.expect("no second check", s -> s.dialogs().isEmpty());
                } finally {
                    Rig.knownFirmware(ConfigStore.configDir(r.a.folder));
                }
            }),
            new Scenario("connect-no-port", "The COM port doesn't exist", new Setup("", false, true), r -> {
                r.pressConnect(r.a);
                r.a.waitFor("failure message", 20, s -> s.dialogs().contains("TNC connection failed"));
                r.a.press("dialog:TNC connection failed", "OK");
                r.a.expect("no TNC", s -> !s.connected());
            }),
            new Scenario("program-exit", "File > Exit with the TNC connected", r -> {
                r.a.chooseExit();
                Rig.check(r.a.awaitExit(20), "A did not exit by itself");
            }),

            // ---- calls
            new Scenario("call-answered", "A calls B, then Disconnect now", r -> {
                r.link(r.a, r.b);
                r.hangUp(r.a);
            }),
            new Scenario("call-answered-listening", "The same with Listen on at both ends", r -> {
                r.listen(r.a, true);
                r.listen(r.b, true);
                r.link(r.a, r.b);
                r.hangUp(r.a);
                r.a.expect("Listen back on", s -> s.json().get("mode").getAsString().equals("LISTEN"));
                r.b.expect("Listen back on", s -> s.json().get("mode").getAsString().equals("LISTEN"));
            }),
            new Scenario("call-incoming", "B calls A, so A starts as IRS", r -> {
                r.link(r.b, r.a);
                r.hangUp(r.b);
            }),
            new Scenario("call-no-answer", "A calls a station that isn't there", r -> noAnswer(r, false)),
            new Scenario("call-no-answer-listening", "The same with Listen on", r -> noAnswer(r, true)),
            new Scenario("call-cancel", "A stops its own call", r -> cancelCall(r, false)),
            new Scenario("call-cancel-listening", "The same with Listen on", r -> cancelCall(r, true)),
            new Scenario("call-heard", "B is listening while A calls someone else", r -> {
                r.listen(r.b, true);
                r.startCall(r.a, NOBODY);
                r.b.waitFor("a connect frame", r.secs(10, 60),
                        s -> s.field("fec", "transcript").contains(r.modemB.connectFrame));
                Station.sleep(r.secs(1000, 8000));
                r.a.press("dialog:Calling", "Abort");
                r.a.waitFor("Calling window closed", 10, s -> !s.dialogs().contains("Calling"));
                r.settle(r.a);
                r.settle(r.b);
            }),
            new Scenario("call-longpath", "A calls B with Longpath checked", r -> {
                r.a.press("main", "longpath");
                try {
                    r.link(r.a, r.b);
                    r.a.expect("LONGPATH in the title", s ->
                            s.window("arq").get("title").getAsString().contains("via LONGPATH"));
                    r.hangUp(r.a);
                } finally {
                    r.a.press("main", "longpath");
                }
            }),

            // ---- text and changeover
            new Scenario("text-both-ways", "Text as ISS, text held as IRS, CHO after traffic", r -> {
                r.link(r.a, r.b);
                r.send(r.a, "arq", "hello from A");
                r.waitForText(r.b, "arq", "hello from A");
                r.send(r.b, "arq", "held at B");
                r.b.expect("text held in App TX", s -> s.field("arq", "appTx").contains("held at B"));
                r.a.press("arq", "CHO after traffic");
                r.waitForTurn(r.b, r.a);
                r.waitForText(r.a, "arq", "held at B");
                r.hangUp(r.b);
            }),
            new Scenario("text-long", "More than one block, with characters outside ASCII", r -> {
                r.link(r.a, r.b);
                r.send(r.a, "arq", LONG_TEXT);
                r.waitForText(r.b, "arq", "END OF LONG TEXT");
                r.hangUp(r.a);
            }),
            new Scenario("cho-with-compose", "CHO after traffic with unsent text in Compose", r -> {
                r.link(r.a, r.b);
                r.a.type("arq", "compose", "left in compose");
                r.a.press("arq", "CHO after traffic");
                r.waitForTurn(r.b, r.a);
                r.waitForText(r.b, "arq", "left in compose");
                r.hangUp(r.b);
            }),
            new Scenario("cho-now", "Dump traffic & CHO NOW!", r -> {
                r.link(r.a, r.b);
                r.a.press("arq", "Dump traffic & CHO NOW!");
                r.waitForTurn(r.b, r.a);
                r.hangUp(r.b);
            }),
            new Scenario("cho-canned", "Canned CHO", r -> {
                r.link(r.a, r.b);
                r.a.press("arq", "Canned CHO");
                r.waitForTurn(r.b, r.a);
                r.waitForText(r.b, "arq", "KKK");
                r.hangUp(r.b);
            }),
            new Scenario("seize", "B takes the link while IRS", r -> {
                r.link(r.a, r.b);
                r.b.press("arq", "Seize");
                r.waitForTurn(r.b, r.a);
                r.hangUp(r.b);
            }),

            // ---- ending a link
            new Scenario("disc-when-finished", "Disc. when finished with text in Compose", r -> {
                r.link(r.a, r.b);
                r.a.type("arq", "compose", "last words");
                r.a.press("arq", "Disc. when finished");
                r.waitForLinkEnd();
                r.waitForText(r.b, "arq", "last words");
            }),
            new Scenario("disc-canned", "Canned text disc.", r -> {
                r.link(r.a, r.b);
                r.a.press("arq", "Canned text disc.");
                r.waitForLinkEnd();
                r.waitForText(r.b, "arq", "SK");
            }),
            new Scenario("emergency-iss", "Emergency Disconnect as ISS", r -> {
                r.link(r.a, r.b);
                r.a.press("arq", "Disconnect");
                r.waitForLinkEnd();
            }),
            new Scenario("emergency-irs", "Emergency Disconnect as IRS", r -> {
                r.link(r.b, r.a);
                r.a.press("arq", "Disconnect");
                r.waitForLinkEnd();
            }),
            new Scenario("close-iss", "Close the window as ISS and choose Disconnect", r -> {
                r.link(r.a, r.b);
                closeAndDisconnect(r);
            }),
            new Scenario("close-irs", "Close the window as IRS and choose Disconnect", r -> {
                r.link(r.b, r.a);
                closeAndDisconnect(r);
            }),
            new Scenario("exit-linked-iss", "Exit during a link as ISS and choose Disconnect", r -> {
                r.link(r.a, r.b);
                exitAndDisconnect(r);
            }),
            new Scenario("exit-linked-irs", "Exit during a link as IRS and choose Disconnect", r -> {
                r.link(r.b, r.a);
                exitAndDisconnect(r);
            }),
            new Scenario("abort-iss", "Abort as ISS. B loses the link without a disconnect", r -> {
                r.link(r.a, r.b);
                r.abort(r.a, "arq");
                r.waitForLinkEnd();
            }),
            new Scenario("abort-irs", "Abort as IRS. B loses the link without a disconnect", r -> {
                r.link(r.b, r.a);
                r.abort(r.a, "arq");
                r.waitForLinkEnd();
            }),

            // ---- FEC
            new Scenario("fec-normal", "Send FEC, Normal", r -> fec(r, "Normal")),
            new Scenario("fec-fast", "Send FEC, Fast", r -> fec(r, "Fast")),
            new Scenario("fec-200", "Send FEC, 200 baud", r -> fec(r, "200 baud")),
            new Scenario("fec-cq", "CQ", r -> {
                r.listen(r.a, true);
                r.listen(r.b, true);
                r.a.press("fec", "CQ");
                r.waitForText(r.b, "fec", "CQ CQ de " + r.a.call);
                fecDone(r);
            }),
            new Scenario("fec-abort", "Abort during FEC", r -> {
                r.listen(r.a, true);
                r.send(r.a, "fec", LONG_TEXT);
                r.a.press("fec", "Send FEC");
                r.a.waitFor("FEC on the air", 20, s -> s.flag("fecSending"));
                Station.sleep(r.secs(1000, 4000));
                r.abort(r.a, "fec");
                fecDone(r);
            }),
            new Scenario("fec-listen-off", "Listen turned off during FEC", r -> {
                r.listen(r.a, true);
                r.send(r.a, "fec", "listen goes off during this");
                r.a.press("fec", "Send FEC");
                r.a.waitFor("FEC on the air", 20, s -> s.flag("fecSending"));
                // The text must be on its way first, or the two could be captured in either order.
                Station.sleep(r.secs(400, 1500));
                r.a.close("fec");
                fecDone(r);
            }),

            // ---- the rest
            new Scenario("xmit-inhibit", "XMIT Inhibit on and off, and what it blocks", r -> {
                r.listen(r.a, true);
                r.a.menu("TNC", "XMIT Inhibit");
                r.a.waitFor("XMIT Inhibit on", 10, s -> s.flag("xmitInhibited"));
                r.a.expect("Begin ARQ, Send FEC and CQ blocked", s -> s.button("main", "Begin ARQ").equals("off")
                        && s.button("fec", "Send FEC").equals("off") && s.button("fec", "CQ").equals("off"));
                r.settle(r.a);
                r.a.menu("TNC", "XMIT Inhibit");
                r.a.waitFor("XMIT Inhibit off", 10, s -> !s.flag("xmitInhibited"));
                r.a.expect("Begin ARQ back", s -> s.button("main", "Begin ARQ").equals("on"));
                r.settle(r.a);
            }),
            new Scenario("mailbox", "The TNC's mailbox is on, and turned off from the ARQ window",
                    new Setup("TL Y\n", false, false), r -> {
                r.link(r.a, r.b);
                r.a.waitFor("mailbox button", 10, s -> s.button("arq", "disable mailbox").equals("on"));
                r.a.press("arq", "disable mailbox");
                r.settle(r.a);
                r.a.expect("no mailbox warning", s -> s.button("arq", "disable mailbox").isEmpty());
                r.hangUp(r.a);
            }),
            new Scenario("macro", "A macro with all four kinds of line", r -> {
                r.link(r.a, r.b);
                r.a.press("arq", Rig.MACRO);
                r.a.waitFor("macro to finish", r.secs(10, 60),
                        s -> s.field("arq", "notice").contains(Rig.MACRO + " \u2014 done"));
                r.a.expect("typed and literal lines in Compose", s ->
                        s.field("arq", "compose").equals("typed by macro\n>literal arrow"));
                r.waitForText(r.b, "arq", "sent by macro");
                r.hangUp(r.a);
            }),

            // ---- PK-232 tools
            new Scenario("tool-debug-command", "A command typed into the Debug Monitor", r -> {
                r.a.menu("TNC", "Dev Tools", "Debug Monitor\u2026");
                r.a.type("other:Debug Monitor", "command", "HP");
                r.a.type("other:Debug Monitor", "payload", "N");
                r.a.press("other:Debug Monitor", "Send");
                r.settle(r.a);
                r.a.close("other:Debug Monitor");
            }),
            new Scenario("tool-ubit10", "UBIT 10 turned off and on in its window", r -> {
                r.a.menu("TNC", "Dev Tools", "UBIT 10\u2026");
                r.settle(r.a);
                r.a.press("other:UBIT 10", "Disable");
                r.settle(r.a);
                r.a.press("other:UBIT 10", "Enable");
                r.settle(r.a);
                r.a.close("other:UBIT 10");
            }),
            new Scenario("tool-display", "One reading of the front-panel lamps", r -> {
                r.a.menu("TNC", "Dev Tools", "Display\u2026");
                r.a.press("other:TNC Display", "Read");
                r.settle(r.a);
                r.a.close("other:TNC Display");
            }),
            new Scenario("tool-pd-bug-check", "The PD bug check", r -> {
                r.a.menu("TNC", "Dev Tools", "PD bug check\u2026");
                r.a.press("other:PD bug check", "Radio OFF or switch TNC to Radio 2 port");
                r.a.press("other:PD bug check", "Check for Bug");
                r.a.waitFor("verdict", r.secs(15, 60), s -> s.windows("other").toString()
                        .matches("(?s).*(BUG PRESENT|PD OK|Unexpected Runtime).*"));
                r.settle(r.a);
                r.a.close("other:PD bug check");
            })
    );

    /** Run only when named. These measure something, and have no baseline. */
    static final List<Scenario> EXTRA = List.of(
            new Scenario("fec-repeat", "60 short FEC messages from each end, counting damaged ones", r -> {
                r.listen(r.a, true);
                r.listen(r.b, true);
                String fromA = sendMany(r, r.a, r.b);
                String fromB = sendMany(r, r.b, r.a);
                Rig.check(fromA.isEmpty() && fromB.isEmpty(), "damaged from A: " + fromA + "; from B: " + fromB);
            }),
            new Scenario("fec-custom", "Custom FEC from A, which must be a patched TNC", r -> {
                try {
                    r.connectForTheFirstTime(r.a);
                    r.listen(r.b, true);
                    customFec(r, "fec");
                    r.a.expect("the custom FEC beside its button", s -> s.button("fec", "Custom: P-I 200, x3").contains("selected"));
                    r.send(r.a, "fec", "three at 200");
                    r.a.press("fec", "Send FEC");
                    r.waitForText(r.b, "fec", "three at 200");
                    fecDone(r);
                    r.a.waitForCommand("PD2,3", 0, 5);
                } finally {
                    Rig.knownFirmware(ConfigStore.configDir(r.a.folder));
                }
            }),
            new Scenario("text-repeat", "The long text in several links, counting the links that timed out", Scenarios::longTexts),
            new Scenario("leftover-text", "B aborts while A has much to send. The next link must not get the rest", r -> {
                breakLinkWithTextLeft(r);
                r.link(r.a, r.b);
                r.send(r.a, "arq", "the second link");
                r.waitForText(r.b, "arq", "the second link");
                String got = r.b.state().field("arq", "transcript");
                r.hangUp(r.a);
                Rig.check(!got.contains("fox") && !got.contains("END OF"), "The second link got text of the first: " + got);
            }),
            new Scenario("leftover-text-fec", "The same, but then A sends FEC", r -> {
                breakLinkWithTextLeft(r);
                r.listen(r.a, true);
                r.listen(r.b, true);
                r.send(r.a, "fec", "to everyone");
                r.a.press("fec", "Send FEC");
                r.waitForText(r.b, "fec", "to everyone");
                fecDone(r);
                String got = r.b.state().field("fec", "transcript");
                Rig.check(!got.contains("fox") && !got.contains("END OF"), "FEC had text of the link: " + got);
            }),
            new Scenario("disconnect-calling", "TNC > Disconnect while A calls. It has to stop first", r -> {
                r.startCall(r.a, NOBODY);
                Station.sleep(r.secs(1000, 6000));
                stopsAtDisconnect(r);
            }),
            new Scenario("disconnect-fec", "The same during FEC", r -> {
                r.listen(r.a, true);
                r.send(r.a, "fec", LONG_TEXT);
                r.a.press("fec", "Send FEC");
                r.a.waitFor("FEC on the air", 20, s -> s.flag("fecSending"));
                Station.sleep(r.secs(1000, 6000));
                stopsAtDisconnect(r);
            }),
            new Scenario("settings-on-air", "PK-232: PT200, PTHUFF, UCMD 0 and ARQTMO changed, and what that does", r -> {
                try {
                    both(r, "PTHUFF", "0");
                    longText(r, "without compression");
                    both(r, "PTHUFF", "1");
                    both(r, "PT200", "OFF");
                    longText(r, "with compression, PT200 off");
                    both(r, "PT200", "ON");
                    both(r, "UCMD 0", "1");
                    longText(r, "with compression, UCMD 0 at 1");
                    r.a.parameter("ARQTMO", "20");
                    long started = System.nanoTime();
                    r.startCall(r.a, NOBODY);
                    r.a.waitFor("\"no answer\"", 90, s -> s.field("main", "calling").contains("no answer"));
                    long lasted = (System.nanoTime() - started) / 1_000_000_000;
                    // The program's own timer says it first. The TNC takes no settings until it has given up too.
                    Station.sleep(8_000);
                    r.settle(r.a);
                    Rig.check(lasted >= 15 && lasted <= 30, "ARQTMO 20, but the call lasted " + lasted + " s");
                } finally {
                    for (String key : List.of("PTHUFF", "PT200", "UCMD 0")) {
                        both(r, key, null);
                    }
                    r.a.parameter("ARQTMO", null);
                }
            }),
            new Scenario("fec-long", "About 1,500 characters in one FEC send", r -> {
                r.listen(r.a, true);
                r.listen(r.b, true);
                String text = "The quick brown fox jumps over the lazy dog 0123456789.\n".repeat(26) + "END OF FEC";
                r.send(r.a, "fec", text);
                r.a.press("fec", "Send FEC");
                r.b.waitFor("end of the text", r.secs(60, 1200), s -> s.field("fec", "transcript").contains("END OF FEC"));
                r.a.waitFor("end of FEC", r.secs(60, 300), s -> !s.flag("fecSending"));
                r.settle(r.a);
                long whole = r.b.state().field("fec", "transcript").lines()
                        .filter("The quick brown fox jumps over the lazy dog 0123456789."::equals).count();
                Rig.check(whole == 26, "Only " + whole + " of 26 lines arrived whole");
            })
    );

    /** A has text left in its modem when the link ends. An SCS modem is so fast that it needs more of it. */
    private static void breakLinkWithTextLeft(Rig r) {
        int times = r.modemA.isAea() ? 1 : 10;
        r.link(r.a, r.b);
        r.send(r.a, "arq", String.join("\n", Collections.nCopies(times, LONG_TEXT)));
        r.waitForText(r.b, "arq", "brown fox");
        r.abort(r.b, "arq");
        r.waitForLinkEnd();
        long arrived = r.b.state().field("arq", "transcript").lines().filter("END OF LONG TEXT"::equals).count();
        System.out.println("      " + arrived + " of " + times + " long texts had arrived when the link broke");
        // The simulated modems send everything at once.
        Rig.check(!r.real || arrived < times, "All of the text had arrived, so nothing could be left over");
        r.closeFinishedLinks(r.a);
        r.closeFinishedLinks(r.b);
    }

    private static void stopsAtDisconnect(Rig r) throws IOException {
        long before = r.a.captureSize();
        r.disconnect(r.a);
        String sent = CaptureScript.of(r.a.captureSince(before), r.a.call, "-").toString();
        System.out.println("      at the disconnect: " + sent);
        r.connect(r.a);
        r.settle(r.a);
    }

    private static void both(Rig r, String key, String value) {
        r.a.parameter(key, value);
        r.b.parameter(key, value);
    }

    private static void longText(Rig r, String how) {
        r.link(r.a, r.b);
        long started = System.nanoTime();
        r.send(r.a, "arq", LONG_TEXT);
        r.waitForText(r.b, "arq", "END OF LONG TEXT");
        String got = r.b.state().field("arq", "transcript");
        long whole = got.lines().filter("The quick brown fox jumps over the lazy dog 0123456789."::equals).count();
        System.out.println("      " + how + ": " + (System.nanoTime() - started) / 1_000_000_000 + " s, " + whole
                + " of 12 lines whole");
        r.hangUp(r.a);
        r.closeFinishedLinks(r.a);
        r.closeFinishedLinks(r.b);
        Rig.check(whole == 12, how + ": the text was damaged");
    }

    /** A link that times out is counted and doesn't end it, because one is no news. */
    private static void longTexts(Rig r) {
        int links = Integer.getInteger("ptr.testrig.links", 10);
        int lost = 0;
        int damaged = 0;
        for (int i = 1; i <= links; i++) {
            r.link(r.a, r.b);
            long started = System.nanoTime();
            r.send(r.a, "arq", LONG_TEXT);
            State end = r.b.waitFor("end of the text or the link", r.secs(20, 400),
                    s -> !s.linked() || s.field("arq", "transcript").contains("END OF LONG TEXT"));
            String got = end.field("arq", "transcript");
            boolean all = got.contains("END OF LONG TEXT");
            long whole = got.lines().filter("The quick brown fox jumps over the lazy dog 0123456789."::equals).count();
            System.out.println("      link " + i + ": " + (all ? "all, " + whole + " of 12 lines whole" : "lost")
                    + " after " + (System.nanoTime() - started) / 1_000_000_000 + " s");
            if (all) {
                damaged += whole == 12 ? 0 : 1;
                r.hangUp(r.a);
            } else {
                lost++;
                r.waitForLinkEnd();
            }
            r.closeFinishedLinks(r.a);
            r.closeFinishedLinks(r.b);
        }
        Rig.check(lost == 0 && damaged == 0, lost + " of " + links + " links timed out, " + damaged + " had damaged text");
    }

    /** What only a PK-232 has. The rest is about the program's buttons, so it is for every modem. */
    private static final Set<String> PK232_ONLY = Set.of("connect-init-lines", "connect-first-time", "fec-fast",
            "fec-200", "xmit-inhibit", "mailbox", "tool-debug-command", "tool-ubit10", "tool-display",
            "tool-pd-bug-check");

    /** It has no window for the front of the TNC, and the PK-232's others are tried there. */
    private static final Set<String> NOT_ON_A_PK900 = Set.of("tool-display", "connect-first-time");

    /** Those of {@link #EXTRA} that every modem can do. The others are about a PK-232's FEC or its settings. */
    private static final Set<String> EXTRA_FOR_ALL = Set.of("text-repeat", "leftover-text", "leftover-text-fec",
            "disconnect-calling", "disconnect-fec", "fec-long");

    /** What only the SCS modems have. */
    private static final List<Scenario> SCS_ONLY = List.of(
            new Scenario("fec-custom", "Custom FEC: Pactor-II at 400 baud, long cycle, 3 times", r -> {
                r.listen(r.a, true);
                r.listen(r.b, true);
                r.a.press("fec", "Change\u2026");
                r.a.type("dialog:Custom FEC", "level", "Pactor-II");
                r.a.type("dialog:Custom FEC", "speed", "400 baud");
                r.a.type("dialog:Custom FEC", "cycle", "Long");
                r.a.type("dialog:Custom FEC", "times", "3 times");
                r.a.press("dialog:Custom FEC", "OK");
                r.a.expect("the custom FEC beside its button",
                        s -> s.button("fec", "Custom: P-II 400, long, x3").contains("selected"));
                r.send(r.a, "fec", "three at 400");
                r.a.press("fec", "Send FEC");
                r.waitForText(r.b, "fec", "three at 400");
                fecDone(r);
            }),
            new Scenario("tool-debug-command", "A command typed into the Debug Monitor", r -> {
                r.a.menu("TNC", "Dev Tools", "Debug Monitor\u2026");
                r.a.type("other:Debug Monitor", "command", "%V");
                r.a.press("other:Debug Monitor", "Send");
                r.settle(r.a);
                r.a.close("other:Debug Monitor");
            })
    );

    /** A normal run. */
    static List<Scenario> all(Kind modemA, Kind modemB) {
        List<Scenario> all = modemA == Kind.PK232 ? ALL : modemA.isAea() ? ALL.stream().filter(s -> !NOT_ON_A_PK900.contains(s.name())).toList()
                : Stream.concat(ALL.stream().filter(s -> !PK232_ONLY.contains(s.name())), SCS_ONLY.stream()).toList();
        Fec faster = new Fec(2, 400, Fec.Cycle.LONG, 3);
        return all.stream().filter(s -> switch (s.name()) {
            case "call-heard" -> modemB.connectFrame != null;
            case "fec-custom" -> modemA.canSend(faster) && modemB.canSend(faster);
            case "tool-debug-command" -> modemA.macroCommand != null;
            default -> true;
        }).toList();
    }

    /** Run only when named. */
    static List<Scenario> extra(Kind modemA, Kind modemB) {
        List<Scenario> extra = modemA.isAea() ? EXTRA : EXTRA.stream().filter(s -> EXTRA_FOR_ALL.contains(s.name())).toList();
        return Stream.of(extra, List.of(WanderScenario.WANDER, ClashScenario.CLASH), OnAirScenarios.all(modemA, modemB), TryScenarios.all(modemA, modemB))
                .flatMap(List::stream).toList();
    }

    /** Fewer for a quick try. */
    private static final int REPEATS = Integer.getInteger("ptr.testrig.repeats", 60);

    /** @return what arrived damaged, or empty when nothing did */
    private static String sendMany(Rig r, Station from, Station to) {
        from.press("fec", "Fast");
        List<String> messages = new java.util.ArrayList<>();
        for (int i = 1; i <= REPEATS; i++) {
            String message = String.format("%s%02d THE QUICK FOX", from.name, i);
            messages.add(message);
            r.send(from, "fec", message);
            from.press("fec", "Send FEC");
            from.waitFor("FEC on the air", 20, s -> s.flag("fecSending"));
            from.waitFor("end of FEC", r.secs(20, 120), s -> !s.flag("fecSending"));
            // Until the sender listens again, so the next one starts the way a real one does.
            from.settle(400);
        }
        Station.sleep(r.secs(500, 4000));
        List<String> heard = to.state().field("fec", "transcript").lines().toList();
        List<String> bad = messages.stream().filter(m -> !heard.contains(m)).map(m -> m.substring(0, 3)).toList();
        List<String> instead = heard.stream()
                .filter(l -> l.contains("QUICK") && l.contains("FOX") || l.startsWith(from.name))
                .filter(l -> !messages.contains(l)).toList();
        return bad.isEmpty() ? "" : bad.size() + " of " + REPEATS + " " + bad + ", heard instead " + instead;
    }

    private Scenarios() {
    }

    static void noAnswer(Rig r, boolean listening) throws IOException {
        r.listen(r.a, listening);
        long before = r.a.captureSize();
        long started = System.nanoTime();
        r.startCall(r.a, NOBODY);
        r.a.waitFor("\"no answer\"", r.secs(15, 90),
                s -> s.field("main", "calling").contains("no answer"));
        // A call that began while a real PTC-II sent its Morse ID lasted 4 s, and said "no answer" too.
        long lasted = (System.nanoTime() - started) / 1_000_000_000;
        Rig.check(lasted >= r.secs(0, 30), "The call only lasted " + lasted + " s");
        if (listening && r.modemA.isAea()) {
            // The TNC gives up a moment after the program does, and is then in standby. The screen says
            // Listen all along, so only the command shows that it is true again.
            r.a.waitForCommand("PN", before, 20);
        }
        r.settle(r.a);
    }

    static void cancelCall(Rig r, boolean listening) {
        r.listen(r.a, listening);
        r.startCall(r.a, NOBODY);
        r.a.waitFor("Calling window", 10, s -> s.dialogs().contains("Calling"));
        Station.sleep(r.secs(1000, 5000));
        r.a.press("dialog:Calling", "Abort");
        r.a.waitFor("Calling window closed", 10, s -> !s.dialogs().contains("Calling"));
        r.settle(r.a);
    }

    private static void closeAndDisconnect(Rig r) {
        r.a.close("arq");
        r.a.waitFor("close question", 10, s -> s.dialogs().contains("Close connection"));
        r.a.press("dialog:Close connection", "Disconnect");
        r.waitForLinkEnd();
        r.waitForText(r.b, "arq", "de " + r.a.call + " SK");
    }

    static void exitAndDisconnect(Rig r) {
        r.a.chooseExit();
        r.a.waitFor("exit question", 10, s -> s.dialogs().contains("Exit PactorRATT_Alpha"));
        r.a.press("dialog:Exit PactorRATT_Alpha", "Disconnect");
        Rig.check(r.a.awaitExit(60), "A did not exit by itself");
        r.b.waitFor("end of the link", r.secs(20, 120), s -> !s.linked());
        r.settle(r.b);
    }

    /** 200 baud, 3 times. */
    private static void customFec(Rig r, String window) {
        r.a.press(window, "Change\u2026");
        r.a.type("dialog:Custom FEC", "speed", "200 baud");
        r.a.type("dialog:Custom FEC", "times", "3 times");
        r.a.press("dialog:Custom FEC", "OK");
    }

    private static void fec(Rig r, String speed) {
        r.listen(r.a, true);
        r.listen(r.b, true);
        r.a.press("fec", speed);
        r.send(r.a, "fec", "FEC " + speed + " test");
        r.a.press("fec", "Send FEC");
        r.waitForText(r.b, "fec", "FEC " + speed + " test");
        fecDone(r);
    }

    static void fecDone(Rig r) {
        r.a.waitFor("end of FEC", r.secs(20, 300), s -> !s.flag("fecSending"));
        r.settle(r.a);
    }
}
