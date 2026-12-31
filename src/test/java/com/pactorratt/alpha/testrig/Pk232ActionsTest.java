package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.ToolHost;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.pk232.PdBugResults;
import com.pactorratt.alpha.modem.ModemDriver.AbortProgress;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each driver action sends, against what two real PK-232s were sent for the same button. */
@Execution(ExecutionMode.CONCURRENT)
class Pk232ActionsTest {

    @FunctionalInterface
    private interface Action {
        void run() throws IOException, InterruptedException;
    }

    @TempDir
    Path folder;

    private final RecordingListener heard = new RecordingListener();
    private ScriptedLink tnc;
    private ModemDriver driver;
    private static final Fec NORMAL = Fec.pactor1(100, 2);
    private final List<FecMode> fecModes = new Pk232Modem().fec().modes();
    /** What {@code OP} answers, without its first two letters. */
    private volatile String state = "Pt0R1000";
    /** Commands the TNC turns down. */
    private volatile String refused = "";
    /** Reports idle this long after an FEC command, or never when negative. */
    private volatile int fecReadyMs = 60;
    private int memory;
    private final SimSettings settings = new SimSettings();

    @BeforeEach
    void connect() throws Exception {
        new PdBugResults(folder).save("95 09 13 C2", PdBugResults.Result.BUG);
        tnc = new ScriptedLink(this::answer);
        driver = new Pk232Modem().driver(new DriverContext(new DebugLog(folder), folder, () -> tnc, (transmit, data, from, length) -> watchers.forEach(
                w -> w.traffic(transmit, java.util.Arrays.copyOfRange(data, from, from + length))), note -> {
        }));
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), new RecordingPrompts(false), heard).connected());
        tnc.forget();
    }

    @AfterEach
    void close() {
        driver.close(false);
    }

    private byte[] answer(byte[] sent) {
        if (sent.length < 4 || sent[0] != HostFrameCodec.SOH) {
            return null;
        }
        if (sent[1] == 0x20) {
            return HostFrameCodec.encodeBlock(HostFrameCodec.CTL_DATA_ACK, new byte[] {'X', 'X', 0});
        }
        int from = sent[1] == HostFrameCodec.SOH ? 3 : 2;
        String command = new String(sent, from, sent.length - from - 1, StandardCharsets.US_ASCII);
        if (command.equals(refused)) {
            return frame(0x4F, command.substring(0, 2) + "\u0001");
        }
        byte[] setting = command.length() < 2 ? null : settings.answer(command);
        if (setting != null) {
            return HostFrameCodec.encodeBlock(0x4F, setting);
        }
        switch (command) {
            case "OP" -> {
                return frame(0x4F, "OP" + state);
            }
            case "MM" -> {
                return frame(0x4F, "MM$" + List.of("95", "09", "13", "C2").get(memory++ % 4));
            }
            case "PN" -> state = "PN1R1000";
            case "Pt", "RC" -> state = "Pt0R1000";
            default -> {
                if (command.startsWith("PD")) {
                    state = "PD3S1000";
                    Thread.startVirtualThread(() -> {
                        // As a real one does: first that it is changing mode, which the driver answers with a poll.
                        pause(5);
                        tnc.receive(frame(0x50, "0"));
                        if (fecReadyMs >= 0) {
                            pause(fecReadyMs);
                            tnc.receive(frame(0x50, "3"));
                        }
                    });
                } else if (command.startsWith("PG")) {
                    state = "PG1S1000";
                }
            }
        }
        return frame(0x4F, command.substring(0, 2) + "\0");
    }

    private static byte[] frame(int ctl, String payload) {
        return HostFrameCodec.encodeBlock(ctl, payload.getBytes(StandardCharsets.ISO_8859_1));
    }

    private void linked(char role) throws Exception {
        state = "PG3" + role + "2000";
        tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        driver.linkState();
        await(() -> heard.events.contains("up N0BBB"));
        tnc.forget();
    }

    /** Commands and data since the last {@link ScriptedLink#forget}, as in a recording's script. */
    private List<String> sent() {
        StringBuilder capture = new StringBuilder();
        for (byte[] write : tnc.written()) {
            capture.append("t TX ").append(HostFrameCodec.toHex(write)).append('\n');
        }
        return CaptureScript.of(capture.toString(), "N0AAA", "N0BBB");
    }

    /** Everything since the last {@link ScriptedLink#forget}, with the polls that {@link #sent} leaves out. */
    private List<String> frames() {
        List<String> out = new ArrayList<>();
        for (byte[] write : tnc.written()) {
            int from = write[1] == HostFrameCodec.SOH ? 3 : 2;
            out.add(new String(write, from, write.length - from - 1, StandardCharsets.ISO_8859_1));
        }
        return out;
    }

    /** What followed an action in a recording, up to the next one. {@code TL} is the ARQ window's own. */
    private static List<String> recorded(String file, String did, int time) throws IOException {
        List<String> script = CaptureScript.of(
                Files.readString(Path.of("src/test/resources/pk232-baseline", file + ".txt")), "N0AAA", "N0BBB");
        int at = -1;
        for (int i = 0; i < time; i++) {
            do {
                at++;
            } while (!script.get(at).equals("== " + did));
        }
        List<String> out = new ArrayList<>();
        for (String line : script.subList(at + 1, script.size())) {
            if (line.startsWith("== ")) {
                break;
            }
            if (!line.equals("cmd TL")) {
                out.add(line);
            }
        }
        // The one that empties the TNC once the link is over, which it never is here. PkTextLeftTest is about that.
        if (out.size() > 1 && out.getLast().equals("cmd TC")) {
            out.removeLast();
        }
        return out;
    }

    private void sameAs(String file, String did, Action action) throws Exception {
        tnc.forget();
        action.run();
        List<String> expected = recorded(file, did, 1);
        await(() -> sent().size() >= expected.size());
        assertEquals(expected, sent(), file + ": " + did);
    }

    // ---- against the recordings

    @Test
    void sendingEndActions() throws Exception {
        linked('S');
        sameAs("text-both-ways-A", "arq: press Send", () -> driver.sendText("hello from A"));
        sameAs("cho-now-A", "arq: press Change over now!", driver::changeoverNow);
        sameAs("cho-canned-A", "arq: press Canned changeover", () -> driver.sendThenChangeover("KKK"));
        sameAs("cho-with-compose-A", "arq: press Change over when sent", () -> {
            driver.sendText("left in compose");
            driver.sendThenChangeover("");
        });
        sameAs("disc-when-finished-A", "arq: press Disconnect when sent", () -> {
            driver.sendText("last words");
            driver.sendThenDisconnect("");
        });
        sameAs("disc-canned-A", "arq: press Canned disconnect", () -> driver.sendThenDisconnect("SK"));
        sameAs("call-answered-A", "arq: press Disconnect now", () -> driver.disconnectNow(""));
        sameAs("emergency-iss-A", "arq: press Disconnect anyway", () -> driver.disconnectNow(""));
        sameAs("close-iss-A", "dialog:Close connection: press Disconnect",
                () -> driver.disconnectNow("de N0AAA SK"));
        sameAs("mailbox-A", "arq: press Disable mailbox", driver::turnMailboxOff);
    }

    @Test
    void receivingEndActions() throws Exception {
        linked('R');
        sameAs("seize-B", "arq: press Seize link", driver::seize);
        sameAs("emergency-irs-A", "arq: press Disconnect anyway", () -> driver.disconnectNow(""));
        sameAs("close-irs-A", "dialog:Close connection: press Disconnect",
                () -> driver.disconnectNow("de N0AAA SK"));
    }

    @Test
    void callsAndTransmitInhibit() throws Exception {
        sameAs("call-longpath-A", "main: press Call (ARQ)", () -> driver.call("N0BBB", true));
        sameAs("call-cancel-A", "dialog:Calling: press Abort", driver::cancelCall);
        sameAs("call-answered-A", "main: press Call (ARQ)", () -> driver.call("N0BBB", false));
        driver.cancelCall();
        sameAs("xmit-inhibit-A", "menu: Modem > XMIT Inhibit", () -> driver.setTransmitInhibit(true));
        tnc.forget();
        driver.setTransmitInhibit(false);
        assertEquals(recorded("xmit-inhibit-A", "menu: Modem > XMIT Inhibit", 2), sent());
    }

    @Test
    void fecWithListenOn() throws Exception {
        driver.setListen(true);
        for (FecMode mode : fecModes) {
            String file = List.of("fec-fast-A", "fec-normal-A", "fec-200-A").get(fecModes.indexOf(mode));
            int ended = heard.only("fec").size();
            sameAs(file, "fec: press Send FEC", () -> {
                driver.sendFec("FEC " + mode.name() + " test", mode.fec());
                state = "Pt0R1000";
            });
            assertEquals(ended + 1, heard.only("fec").size());
        }
    }

    // ---- deliberate changes

    /** Exiting used to send TC before AG. It is now the same as Emergency Disconnect. */
    @Test
    void disconnectTakesTheLinkFirstWhileTheRoleIsUnknown() throws Exception {
        tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        await(() -> heard.events.contains("up N0BBB"));
        tnc.forget();
        assertEquals("AG, TC, then CTRL-D ($04)", driver.disconnectNow(""));
        assertEquals(List.of("cmd AG", "cmd TC", "data $20 <04>"), sent());
    }

    @Test
    void nothingElseIsSentWhenTheLinkCantBeTaken() throws Exception {
        linked('R');
        refused = "AG";
        assertThrows(IOException.class, () -> driver.disconnectNow("bye"));
        assertEquals(List.of("cmd AG"), sent());
    }

    @Test
    void textCantActAsACommand() throws Exception {
        linked('S');
        driver.sendText("a\u0004b\u001Ac\u0002\u0005\u0006\u0014d\u0007 caf\u00e9\nend");
        driver.sendThenDisconnect("bye\u0004\u0004");
        assertEquals(List.of("data $20 abcd<07> caf?\\rend\\r", "data $20 bye\\r<04>"), sent());
    }

    @Test
    void listenComesBackAfterACallNobodyAnswered() throws Exception {
        driver.setListen(true);
        driver.call("N0ZZZ", false);
        tnc.forget();
        state = "Pt0R1000";
        tnc.receive(frame(0x50, "Timeout\r\n"));
        await(() -> sent().contains("cmd PN"));
        assertEquals(List.of("call failed"), heard.only("call"));
    }

    // ---- commands the user writes

    @Test
    void macroCommandsAreWrittenLikeConfigIni() throws Exception {
        driver.macroCommand("XO Y");
        driver.macroCommand("AA72");
        assertEquals(List.of("cmd XOY", "cmd AA72"), sent());
        for (String bad : List.of("OP", "MM", "AE 6", "X")) {
            assertThrows(IOException.class, () -> driver.macroCommand(bad), bad);
        }
        refused = "XOY";
        assertThrows(IOException.class, () -> driver.macroCommand("XO Y"));
        assertEquals(List.of("cmd XOY", "cmd AA72", "cmd XOY"), sent());
    }

    @Test
    void aTypedCommandGoesOutAsItIs() throws Exception {
        driver.sendTyped(List.of(" HP ", "N"));
        assertEquals(List.of("cmd HPN"), sent());
        assertThrows(IOException.class, () -> driver.sendTyped(List.of("HPN", "")));
    }

    // ---- a tool window

    private final List<ToolHost.Watcher> watchers = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final ToolHost host = new ToolHost() {
        @Override
        public ModemDriver modem() {
            return driver;
        }

        @Override
        public boolean connected() {
            return driver.isOpen();
        }

        @Override
        public Runnable watch(Watcher watcher) {
            watchers.add(watcher);
            return () -> watchers.remove(watcher);
        }

        @Override
        public ModemPrompts prompts() {
            return new RecordingPrompts(false);
        }

        @Override
        public DebugLog debugLog() {
            return new DebugLog(folder);
        }
    };

    /** Closing its window doesn't stop a transmission, and the result isn't shown in the next window. */
    @Test
    void aBugCheckOutlivesItsWindow() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        ModemTool tool = new Pk232Modem().tools().stream().filter(t -> t.name().startsWith("PD bug")).findFirst()
                .orElseThrow();
        JFrame first = opened(tool);
        startBugCheck(first);
        await(() -> CaptureScript.withoutSetUp(sent()).size() == 2);
        assertEquals("cmd PD1,3", CaptureScript.withoutSetUp(sent()).getFirst());
        await(() -> texts(first).contains("Waiting for Traffic"));
        onEdt(() -> {
            first.dispose();
            return null;
        });

        JFrame second = opened(tool);
        assertTrue(texts(second).contains("Waiting for Traffic"), () -> "" + texts(second));
        tnc.receive(frame(0x50, "4"));
        tnc.receive(frame(0x50, "3"));
        await(() -> texts(second).contains("Ready"));
        assertFalse(texts(second).contains("Unexpected Runtime"));

        startBugCheck(second);
        await(() -> texts(second).contains("Waiting for Traffic"));
        tnc.receive(frame(0x50, "4"));
        tnc.receive(frame(0x50, "3"));
        await(() -> texts(second).contains("Unexpected Runtime"));
        startBugCheck(second);
        await(() -> texts(second).contains("Waiting for Traffic"));
        driver.close(false);
        await(() -> texts(second).contains("The modem is not connected."));
        onEdt(() -> {
            second.dispose();
            return null;
        });
    }

    /** Displayable, as when it is on screen. Closing one that isn't goes unreported. */
    private JFrame opened(ModemTool tool) throws Exception {
        return onEdt(() -> {
            JFrame window = tool.open().apply(host);
            window.pack();
            return window;
        });
    }

    private static void startBugCheck(JFrame window) throws Exception {
        onEdt(() -> {
            for (Component c : WindowDriver.all(window)) {
                if (c instanceof JCheckBox safety) {
                    safety.setSelected(true);
                }
            }
            for (Component c : WindowDriver.all(window)) {
                if (c instanceof JButton button) {
                    button.doClick(0);
                }
            }
            return null;
        });
    }

    private static List<String> texts(JFrame window) {
        return WindowDriver.all(window).stream().filter(JLabel.class::isInstance)
                .map(label -> ((JLabel) label).getText()).toList();
    }

    private static <T> T onEdt(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    // ---- FEC and the TNC's change of mode

    /** The fault in docs/BugsQuirks.md: text sent before the TNC is ready can lose characters. */
    @Test
    void fecTextWaitsUntilTheTncIsReady() throws Exception {
        fecReadyMs = 300;
        Thread sending = Thread.startVirtualThread(() -> quietly(() -> driver.sendFec("CQ", NORMAL)));
        await(() -> sent().equals(List.of("cmd PD")));
        Thread.sleep(150);
        assertEquals(List.of("cmd PD"), sent());
        sending.join(2000);
        assertEquals(List.of("cmd PD", "data $20 CQ\\r<04>"), sent());
    }

    /** One real FEC start in 280 took 1.06 s. */
    @Test
    void fecTextWaitsForASlowTnc() throws Exception {
        fecReadyMs = 1500;
        Thread sending = Thread.startVirtualThread(() -> quietly(() -> driver.sendFec("CQ", NORMAL)));
        await(() -> frames().contains("PD"));
        Thread.sleep(1200);
        assertEquals(List.of("PD"), frames());
        sending.join(2000);
        assertEquals(List.of("cmd PD", "data $20 CQ\\r<04>"), sent());
    }

    @Test
    void abortDoesNotWaitForTheTncToBeReady() throws Exception {
        fecReadyMs = -1;
        Thread.startVirtualThread(() -> quietly(() -> driver.sendFec("CQ", NORMAL)));
        await(() -> frames().contains("PD"));
        Thread aborting = Thread.startVirtualThread(() -> quietly(() -> driver.abort(AbortWhat.FEC, progress(new ArrayList<>()))));
        Thread.sleep(500);
        assertEquals(List.of("cmd PD", "cmd TC"), sent());
        aborting.join(5000);
    }

    /** A poll sent in that time can be lost too, and then the text waits 2 s for an answer to it. */
    @Test
    void nothingIsSentWhileTheTncChangesToFec() throws Exception {
        fecReadyMs = 300;
        Thread sending = Thread.startVirtualThread(() -> quietly(() -> driver.sendFec("CQ", NORMAL)));
        await(() -> frames().contains("PD"));
        Thread.startVirtualThread(() -> quietly(driver::linkState));
        sending.join(2000);
        List<String> frames = frames();
        assertEquals("CQ\r\u0004", frames.get(frames.indexOf("PD") + 1), () -> "Sent: " + frames);
        await(() -> frames().contains("OP"));
    }

    @Test
    void fecIsSentAnywayWhenTheTncNeverSaysItIsReady() throws Exception {
        fecReadyMs = -1;
        driver.sendFec("CQ", NORMAL);
        assertEquals(List.of("cmd PD", "data $20 CQ\\r<04>"), sent());
    }

    // ---- Listen

    @Test
    void listenChangedDuringALinkIsAppliedAfterIt() throws Exception {
        linked('S');
        driver.setListen(true);
        assertEquals(List.of(), sent());
        state = "Pt0R1000";
        tnc.receive(frame(0x50, "DISCONNECTED: N0BBB\r\n"));
        await(() -> sent().equals(List.of("cmd PN")));
        tnc.forget();
        driver.setListen(false);
        assertEquals(List.of("cmd Pt"), sent());
    }

    @Test
    void refusedListenDoesNotComeOnLater() throws Exception {
        state = "AM0R";
        IOException e = assertThrows(IOException.class, () -> driver.setListen(true));
        assertTrue(e.getMessage().contains("AMTOR Standby"), e.getMessage());
        state = "Pt0R1000";
        driver.call("N0ZZZ", false);
        driver.cancelCall();
        Thread.sleep(200);
        assertFalse(sent().contains("cmd PN"), sent().toString());
    }

    // ---- abort

    @Test
    void abortTriesUntilTheLinkIsDownAndStopsWhatIsWaiting() throws Exception {
        linked('S');
        driver.setListen(true);
        refused = "RC";
        List<String> told = new ArrayList<>();
        Thread abort = Thread.startVirtualThread(() -> quietly(() -> assertTrue(driver.abort(AbortWhat.LINK,
                progress(told)))));
        await(() -> sent().contains("cmd TC"));
        Thread waiting = Thread.startVirtualThread(() -> quietly(() -> driver.sendText("too late?")));
        await(() -> told.contains("retrying"));
        refused = "";
        abort.join(8000);
        waiting.join(2000);
        await(() -> sent().contains("cmd PN"));
        assertEquals(List.of("retrying", "attempted"), told);
        assertEquals(1, heard.only("down").size());
        assertEquals(1, sent().stream().filter("cmd PN"::equals).count());
    }

    @Test
    void abortStopsAnActionThatIsPartway() throws Exception {
        linked('R');
        // The seize is answered late, so the abort arrives before the next step.
        List<String> failures = new ArrayList<>();
        tnc.holdNext(300);
        Thread disconnect = Thread.startVirtualThread(() -> {
            try {
                driver.disconnectNow("bye");
            } catch (IOException | InterruptedException e) {
                failures.add(e.getMessage());
            }
        });
        await(() -> !sent().isEmpty());
        assertTrue(driver.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        disconnect.join(2000);
        assertEquals(List.of("cmd AG", "cmd TC", "cmd RC"), sent());
        assertEquals(List.of("stopped by Abort."), failures);
    }

    @Test
    void abortOfALinkThatIsAlreadyOverSendsNothing() throws Exception {
        assertTrue(driver.abort(AbortWhat.LINK, progress(new ArrayList<>())));
        assertEquals(List.of(), sent());
    }

    // ----

    private static AbortProgress progress(List<String> told) {
        return new AbortProgress() {
            @Override
            public void attempted() {
                told.add("attempted");
            }

            @Override
            public void retrying() {
                told.add("retrying");
            }
        };
    }

    private static void quietly(Action action) {
        try {
            action.run();
        } catch (IOException | InterruptedException ignored) {
            // Looked at through what was sent.
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 250 && !done.getAsBoolean(); i++) {
            Thread.sleep(20);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 5 s");
    }
}
