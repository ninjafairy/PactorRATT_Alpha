package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.testrig.Rig.Kind;
import com.pactorratt.alpha.testrig.Scenarios.Scenario;
import com.pactorratt.alpha.testrig.Station.State;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What PactorRATT does with values it has set itself, or kept to itself, so far. For real modems: one that passes there may
 * be unlocked for users. What to look at is in {@code docs/Settings_Locks_Plan.md}. Each prints what both stations show,
 * because not everything that is odd fails. Run only when named.
 */
final class TryScenarios {

    /** Not one that a modem comes with. {@code #} is a new line. */
    private static final String CONNECT_TEXT = "TESTING THE CONNECT TEXT#ITS SECOND LINE";
    private static final String DEBUG = "other:Debug Monitor";

    private static final List<Scenario> SCS = List.of(
            new Scenario("try-cmsg", "A's modem has a connect text, and B calls A", r -> with(r, r.a,
                    Map.of("CMSG", "1", "CTEXT", CONNECT_TEXT), () -> {
                        r.startCall(r.b, r.a.call);
                        bothLinked(r);
                        r.waitForText(r.b, "arq", "ITS SECOND LINE");
                        r.settle(r.a);
                        r.settle(r.b);
                        Station sends = sender(r);
                        System.out.println("      after the connect text, " + sends.name + " has the link");
                        talk(r, sends);
                    })),
            new Scenario("try-hcr", "HCR 1: an empty line in A's text hands the link over", r -> with(r, r.a, Map.of("HCR", "1"), () -> {
                r.link(r.a, r.b);
                r.send(r.a, "arq", "before the empty line\n\nafter it");
                r.waitForText(r.b, "arq", "before the empty line");
                r.waitForTurn(r.b, r.a);
                String early = transcript(r.b);
                System.out.println("      the rest of the text came " + (early.contains("after it") ? "before" : "not before") + " the changeover");
                r.send(r.b, "arq", "hello from B");
                r.waitForText(r.a, "arq", "hello from B");
                r.b.press("arq", "Change over when sent");
                r.waitForText(r.b, "arq", "after it");
                hangUp(r);
            })),
            new Scenario("try-pduplex", "PDUPLEX 1: A's modem hands over by itself. The buttons have to follow", r -> with(r, r.a,
                    Map.of("PDUPLEX", "1", "PDTIMER", "5"), () -> {
                        r.startCall(r.a, r.b.call);
                        bothLinked(r);
                        r.waitForTurn(r.b, r.a);
                        // Typed while B has the link, so PactorRATT keeps it. Then it must go out before A hands over again.
                        r.send(r.a, "arq", "hello from A");
                        r.send(r.b, "arq", "hello from B");
                        r.waitForText(r.a, "arq", "hello from B");
                        r.b.press("arq", "Change over when sent");
                        r.waitForText(r.b, "arq", "hello from A");
                        r.waitForTurn(r.b, r.a);
                        r.a.press("arq", "Seize link");
                        r.a.waitFor("ISS after Seize", r.secs(10, 60), State::iss);
                        r.waitForTurn(r.b, r.a);
                        hangUp(r);
                    })),
            new Scenario("try-remote", "REMOTE 1: B uses commands of A's modem", r -> with(r, r.a, Map.of("REMOTE", "1"), () -> {
                r.startCall(r.b, r.a.call);
                bothLinked(r);
                ask(r, "//VERSION");
                ask(r, "//DIR");
                ask(r, "//CSD 9");
                takeTheLink(r, r.b);
                talk(r, r.b);
            })),
            new Scenario("try-box", "BOX 1: the same without //", r -> with(r, r.a, Map.of("BOX", "1"), () -> {
                r.startCall(r.b, r.a.call);
                bothLinked(r);
                ask(r, "VERSION");
                ask(r, "DIR");
                ask(r, "CSD 9");
                takeTheLink(r, r.b);
                hangUp(r);
            })),
            new Scenario("try-reset", "REMOTE 1: B restarts A's modem. PactorRATT has to say so, and connect again", r -> with(r, r.a,
                    Map.of("REMOTE", "1"), () -> {
                        r.startCall(r.b, r.a.call);
                        bothLinked(r);
                        takeTheLink(r, r.b);
                        r.send(r.b, "arq", "//RESET");
                        r.b.press("arq", "Change over when sent");
                        State told = r.a.waitFor("the message about the restart", r.secs(30, 180), s -> s.dialogs().contains("Modem connection lost"));
                        System.out.println("      A says: " + told.dialogs());
                        r.a.press("dialog:Modem connection lost", "OK");
                        Rig.check(told.dialogs().contains("has restarted"), "A doesn't say that its modem has restarted");
                        r.b.waitFor("end of the link", r.secs(60, 400), s -> !s.linked());
                        r.connect(r.a);
                    })),
            new Scenario("try-trx", "REMOTE 2: B asks A's modem for its radio channels. No radio there", r -> with(r, r.a,
                    Map.of("REMOTE", "2"), () -> {
                        r.startCall(r.b, r.a.call);
                        bothLinked(r);
                        ask(r, "//TRX L");
                        takeTheLink(r, r.b);
                        hangUp(r);
                    })),
            new Scenario("try-tones-2", "TONES 2 at both ends, with MARK 1700 and SPACE 1500", r -> {
                Map<String, String> tones = Map.of("TONES", "2", "MARK", "1700", "SPACE", "1500");
                with(r, r.a, tones, () -> with(r, r.b, tones, () -> everything(r)));
            }),
            new Scenario("try-phase", "PHASE 5 at one end", r -> with(r, r.a, Map.of("PHASE", "5"), () -> everything(r))),
            new Scenario("try-chobell", "CHOBELL 1 at both ends, as in a new modem", r -> {
                Map<String, String> bell = Map.of("CHOBELL", "1");
                with(r, r.a, bell, () -> with(r, r.b, bell, () -> everything(r)));
            })
    );

    private static final List<Scenario> AEA = List.of(
            new Scenario("try-eas", "EAS on: whether A's own text comes back as B's", r -> typed(r, "EA", () -> everything(r))),
            new Scenario("try-trace", "TRACE on: whether more than the text comes", r -> typed(r, "TR", () -> everything(r))),
            new Scenario("try-ubit17", "UBIT 17: A waits while B sends FEC, for FEC of its own and for a call", r -> with(r, r.a,
                    Map.of("UBIT 17", "ON"), () -> {
                        r.listen(r.a, true);
                        r.listen(r.b, true);
                        busy(r, r.secs(40, 4));
                        // B may need a moment to hear again.
                        r.send(r.a, "fec", "The quick brown fox jumps over the lazy dog.\n".repeat(2) + "after the other one");
                        whileBusy(r);
                        Scenarios.fecDone(r);
                        Station.sleep(r.secs(500, 5_000));
                        // Sent on top of B's own, B can't have heard it. The call is tried all the same.
                        boolean waited = r.b.state().field("fec", "transcript").contains("after the other one");
                        System.out.println("      with FEC, A " + (waited ? "waited" : "didn't wait") + " for B");
                        busy(r, r.secs(40, 2));
                        r.startCall(r.a, r.b.call);
                        whileBusy(r);
                        bothLinked(r);
                        talk(r, r.a);
                        Rig.check(waited, "A sent its FEC on top of B's");
                    })),
            new Scenario("try-rxrev", "RXREV on at one end", r -> with(r, r.a, Map.of("RXREV", "ON"), () -> everything(r))),
            new Scenario("try-txrev", "TXREV on at one end", r -> with(r, r.a, Map.of("TXREV", "ON"), () -> everything(r))),
            new Scenario("try-ptround", "PTROUND on: after FEC, A hears B's", r -> with(r, r.a, Map.of("PTROUND", "ON"), () -> everything(r)))
    );

    /** Needs another modem at B, because the PK drivers take a Ctrl-E out of the text. */
    private static final Scenario ANSWERBACK = new Scenario("try-aab", "AAB: B sends a Ctrl-E, and A's TNC answers", r -> with(r, r.a,
            Map.of("AAB", "THIS IS A"), () -> {
                r.link(r.b, r.a);
                r.send(r.b, "arq", "who are you?\u0005");
                r.waitForText(r.a, "arq", "who are you?");
                r.b.press("arq", "Change over when sent");
                r.waitForTurn(r.a, r.b);
                Station.sleep(r.secs(1_000, 15_000));
                System.out.println("      the answerback " + (transcript(r.b).contains("THIS IS A") ? "came" : "did not come"));
                r.hangUp(r.a);
            }));

    static List<Scenario> all(Kind modemA, Kind modemB) {
        if (modemA.isAea()) {
            // Two PK-232s didn't wait on 2026-12-29, so there it is locked. Nobody has tried a PK-900.
            return Stream.concat(AEA.stream().filter(s -> modemA.id.equals("pk900") || !s.name().equals("try-ubit17")),
                    modemB.isAea() ? Stream.empty() : Stream.of(ANSWERBACK)).toList();
        }
        if (modemA.id.equals("dxp38") || modemB.id.equals("dxp38") || modemB.isAea()) {
            return List.of();
        }
        // The P4dragon doesn't have them all.
        List<String> has = modemA.type.parameters(Path.of("none"), new OptionValues()).all().stream().map(ModemParameter::key).toList();
        return SCS.stream().filter(s -> has.contains("REMOTE") || !s.name().matches("try-(hcr|remote|box|reset|trx)"))
                .filter(s -> modemA.id.equals("ptc2") || !s.name().equals("try-trx")).toList();
    }

    static boolean isOne(Scenario scenario) {
        return scenario.name().startsWith("try-");
    }

    // ---- the parts they are made of

    @FunctionalInterface
    private interface Part {
        void run() throws IOException;
    }

    /** With these settings on the modem, chosen as in the editor. Afterwards it must have its own again. */
    private static void with(Rig r, Station s, Map<String, String> settings, Part part) throws IOException {
        List<String> own = backup(r, s);
        Map<String, String> chosen = new LinkedHashMap<>(settings);
        boolean later = false;
        for (Map.Entry<String, String> one : chosen.entrySet()) {
            later |= !s.choose(one.getKey(), one.getValue());
        }
        if (later) {
            again(r, s);
        }
        part.run();
        show(r);
        for (String key : chosen.keySet()) {
            s.choose(key, null);
        }
        hasItsOwn(r, s, own);
    }

    /** A switch that the editor keeps locked, so it is typed into the Debug Monitor of A. */
    private static void typed(Rig r, String command, Part part) throws IOException {
        List<String> own = backup(r, r.a);
        r.a.menu("Modem", "Dev Tools", "Debug Monitor\u2026");
        r.a.type(DEBUG, "command", command);
        r.a.type(DEBUG, "payload", "Y");
        r.a.press(DEBUG, "Send");
        r.settle(r.a);
        r.a.close(DEBUG);
        part.run();
        show(r);
        hasItsOwn(r, r.a, own);
    }

    private static void again(Rig r, Station s) {
        r.disconnect(s);
        r.connect(s);
        r.settle(s);
    }

    /** Each connect saves what the modem comes with. */
    private static void hasItsOwn(Rig r, Station s, List<String> own) throws IOException {
        again(r, s);
        List<String> now = backup(r, s);
        Rig.check(now.equals(own), s.name + "'s modem doesn't have its own settings again: "
                + now.stream().filter(line -> !own.contains(line) && !line.startsWith("CTEXT")).toList());
    }

    private static List<String> backup(Rig r, Station s) throws IOException {
        Kind modem = s == r.a ? r.modemA : r.modemB;
        Path folder = ConfigStore.configDir(s.folder).resolve("modems").resolve(modem.type.folder());
        return Files.readAllLines(folder.resolve("settings-backup.1"), StandardCharsets.UTF_8).stream()
                .filter(line -> !line.startsWith("#"))
                // A PK-232 and a PK-900 keep the callsigns that PactorRATT set.
                .filter(line -> !modem.isAea() || !line.matches("MY(PT)?CALL\\b.*")).toList();
    }

    private static void bothLinked(Rig r) {
        r.a.waitFor("link", r.secs(10, 90), State::linked);
        r.b.waitFor("link", r.secs(10, 90), State::linked);
    }

    private static String transcript(Station s) {
        return s.state().field("arq", "transcript");
    }

    /**
     * Waits until both ends agree on which one has the link, and it stays there. The last text comes before a handover shows
     * at either end, and a modem that has sent its connect text keeps the link for another 2 s.
     */
    private static Station sender(Rig r) {
        long until = System.nanoTime() + r.secs(15, 90) * 1_000_000_000L;
        long steady = r.secs(1, 5) * 1_000_000_000L;
        Station has = null;
        long since = 0;
        while (true) {
            State a = r.a.state();
            State b = r.b.state();
            Station now = a.iss() && b.irs() ? r.a : a.irs() && b.iss() ? r.b : null;
            if (now == null || now != has) {
                has = now;
                since = System.nanoTime();
            } else if (System.nanoTime() - since >= steady) {
                return has;
            }
            if (System.nanoTime() > until) {
                throw new Station.Failed("the two ends don't agree on who has the link");
            }
            Station.sleep(200);
        }
    }

    private static Station other(Rig r, Station s) {
        return s == r.a ? r.b : r.a;
    }

    /** Text from the end that has the link, a changeover, an answer, and the end. */
    private static void talk(Rig r, Station first) {
        Station second = other(r, first);
        r.send(first, "arq", "hello from " + first.name);
        r.waitForText(second, "arq", "hello from " + first.name);
        first.press("arq", "Change over when sent");
        r.waitForTurn(second, first);
        r.send(second, "arq", "hello from " + second.name);
        r.waitForText(first, "arq", "hello from " + second.name);
        hangUp(r);
    }

    private static void hangUp(Rig r) {
        r.hangUp(sender(r));
    }

    /** A link with text both ways, and FEC both ways. */
    private static void everything(Rig r) {
        r.link(r.a, r.b);
        talk(r, r.a);
        plain(r, "arq");
        r.listen(r.a, true);
        r.listen(r.b, true);
        for (Station from : List.of(r.a, r.b)) {
            r.send(from, "fec", "to everyone from " + from.name);
            r.waitForText(other(r, from), "fec", "to everyone from " + from.name);
            from.waitFor("end of FEC", r.secs(20, 300), s -> !s.flag("fecSending"));
            r.settle(from);
        }
        plain(r, "fec");
    }

    /** Nobody sees their own text as the other's, or a character that nobody typed. */
    private static void plain(Rig r, String window) {
        for (Station s : List.of(r.a, r.b)) {
            String shown = s.state().field(window, "transcript");
            // Swing hands out Windows line ends.
            String odd = shown.replace("\r\n", "\n").chars().filter(c -> c < ' ' && c != '\n').mapToObj(c -> String.format("$%02X", c)).collect(Collectors.joining(" "));
            Rig.check(odd.isEmpty(), s.name + " shows characters that nobody typed: " + odd);
            String own = (window.equals("arq") ? "hello from " : "to everyone from ") + s.name;
            Rig.check(shown.indexOf(own) == shown.lastIndexOf(own), s.name + " shows its own text twice");
        }
    }

    private static void takeTheLink(Rig r, Station s) {
        if (sender(r) != s) {
            s.press("arq", "Seize link");
            r.waitForTurn(s, other(r, s));
        }
    }

    /** B types a command for A's modem and hands over. The modem answers, and not A's user. No answer isn't PactorRATT's fault. */
    private static void ask(Rig r, String command) {
        takeTheLink(r, r.b);
        r.send(r.b, "arq", command);
        r.b.press("arq", "Change over when sent");
        // It can be long, and the modem may or may not hand the link back.
        long until = System.nanoTime() + r.secs(10, 90) * 1_000_000_000L;
        String got;
        do {
            got = answer(r.b.state(), command);
            Station.sleep(r.secs(1_500, 12_000));
        } while (got.isEmpty() ? System.nanoTime() < until : !got.equals(answer(r.b.state(), command)));
        System.out.println("      " + command + ": " + (got.isEmpty() ? "no answer" : got.replaceAll("\\s*\n", " | ")));
        System.out.println("      then " + sender(r).name + " has the link");
    }

    private static String answer(State state, String command) {
        String shown = state.field("arq", "transcript");
        return shown.substring(Math.max(0, shown.lastIndexOf(command) + command.length())).strip();
    }

    /** B sends FEC that takes a while. */
    private static void busy(Rig r, int lines) {
        r.send(r.b, "fec", "The quick brown fox jumps over the lazy dog 0123456789.\n".repeat(lines));
        r.b.waitFor("FEC on the air", 20, s -> s.flag("fecSending"));
        Station.sleep(r.secs(500, 5_000));
    }

    /** What the user sees in that time. */
    private static void whileBusy(Rig r) {
        Station.sleep(r.secs(500, 5_000));
        State a = r.a.state();
        System.out.println("      while the channel is busy, A shows: mode " + a.json().get("mode").getAsString() + ", FEC "
                + (a.flag("fecSending") ? "sending" : "not sending") + ", " + a.field("fec", "linkStatus") + ", " + a.field("main", "calling")
                + (a.dialogs().isEmpty() ? "" : ", " + a.dialogs()));
        r.b.waitFor("end of B's FEC", r.secs(30, 300), s -> !s.flag("fecSending"));
    }

    private static void show(Rig r) {
        for (Station s : List.of(r.a, r.b)) {
            State state = s.state();
            for (String window : List.of("arq", "fec")) {
                String shown = state.field(window, "transcript");
                if (!shown.isBlank()) {
                    String line = shown.strip().replaceAll("\\s*\n", " | ");
                    System.out.println("      " + s.name + " " + window + ": " + (line.length() > 400 ? "…" + line.substring(line.length() - 400) : line));
                }
            }
        }
    }

    private TryScenarios() {
    }
}
