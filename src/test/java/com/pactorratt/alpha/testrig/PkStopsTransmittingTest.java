package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemDriver.AbortProgress;
import com.pactorratt.alpha.modem.ModemDriver.AbortWhat;
import com.pactorratt.alpha.modem.ModemDriver.StillSending;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Whatever goes wrong, a TNC that transmits is told to stop, and the program isn't told that it has while it may not have.
 * Both drivers, since the PK-900's is a copy.
 */
@Execution(ExecutionMode.CONCURRENT)
class PkStopsTransmittingTest {

    private enum Tnc {
        PK232(new Pk232Modem(), List.of("95", "09", "13", "C2")),
        PK900(new Pk900Modem(), List.of("95", "09", "15", "E3"));

        private final ModemType type;
        private final List<String> fingerprint;

        Tnc(ModemType type, List<String> fingerprint) {
            this.type = type;
            this.fingerprint = fingerprint;
        }
    }

    private static final Fec NORMAL = Fec.pactor1(100, 2);
    /** Four blocks. */
    private static final String LONG_TEXT = "CQ DE N0AAA ".repeat(100);

    @TempDir
    Path folder;

    private final RecordingListener heard = new RecordingListener();
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private Tnc kind;
    private ScriptedLink tnc;
    private ModemDriver driver;
    private SimSettings settings;
    private int memory;
    /** {@code Pt}, {@code PN}, {@code PG} or {@code PD}. */
    private volatile String mode = "Pt";
    /** How many answers to each command get lost. The TNC does what it says all the same. */
    private final Map<String, Integer> lost = new ConcurrentHashMap<>();
    /** A command it turns down. */
    private volatile String refused = "";
    /** How many {@code RC} it says OK to without stopping. */
    private volatile int ignored;
    /** The number of the text block whose answer gets lost. */
    private volatile int lostBlock;
    private int blocks;

    private void connect(Tnc which) throws Exception {
        kind = which;
        settings = which == Tnc.PK900 ? SimSettings.ofAPk900() : new SimSettings();
        Rig.knownFirmware(folder);
        tnc = new ScriptedLink(this::answer);
        driver = which.type.driver(new DriverContext(new DebugLog(folder), folder, () -> tnc, null, note -> {
        }));
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, heard).connected());
        tnc.forget();
    }

    @AfterEach
    void close() {
        ignored = 0;
        lost.clear();
        driver.close(true);
    }

    private byte[] answer(byte[] sent) {
        if (sent.length < 4 || sent[0] != HostFrameCodec.SOH) {
            return null;
        }
        if (sent[1] == 0x20) {
            return ++blocks == lostBlock ? null
                    : HostFrameCodec.encodeBlock(HostFrameCodec.CTL_DATA_ACK, new byte[] {'X', 'X', 0});
        }
        String command = text(sent);
        if (command.equals(refused)) {
            return frame(0x4F, command.substring(0, 2) + "\u0001");
        }
        byte[] answer = answer(command);
        return lost.merge(command, -1, Integer::sum) >= 0 ? null : answer;
    }

    private byte[] answer(String command) {
        byte[] setting = command.length() < 2 ? null : settings.answer(command);
        if (setting != null) {
            return HostFrameCodec.encodeBlock(0x4F, setting);
        }
        switch (command) {
            case "OP" -> {
                return frame(0x4F, "OP" + mode + (mode.equals("Pt") ? "0R1000" : mode.equals("PN") ? "1R1000" : "3S1000"));
            }
            case "MM" -> {
                return frame(0x4F, "MM$" + kind.fingerprint.get(memory++ % 4));
            }
            case "Pt", "PN" -> mode = command;
            case "RC" -> {
                if (ignored > 0) {
                    ignored--;
                } else {
                    mode = "Pt";
                }
            }
            default -> {
                if (command.startsWith("PD")) {
                    mode = "PD";
                    Thread.startVirtualThread(() -> {
                        pause(60);
                        tnc.receive(frame(0x50, "3"));
                    });
                } else if (command.startsWith("PG")) {
                    mode = "PG";
                }
            }
        }
        return frame(0x4F, command.substring(0, 2) + "\0");
    }

    private static byte[] frame(int ctl, String payload) {
        return HostFrameCodec.encodeBlock(ctl, payload.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String text(byte[] write) {
        int from = write[1] == HostFrameCodec.SOH ? 3 : 2;
        return new String(write, from, write.length - from - 1, StandardCharsets.ISO_8859_1);
    }

    /** Commands and text since the last {@link ScriptedLink#forget}, without the polls. */
    private List<String> sent() {
        return tnc.written().stream().map(PkStopsTransmittingTest::text).filter(t -> !t.equals("OP")).toList();
    }

    private void linked() throws Exception {
        mode = "PG";
        tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        await(() -> heard.events.contains("up N0BBB"));
        tnc.forget();
    }

    // ---- an FEC send that fails

    @ParameterizedTest
    @EnumSource
    void aLostTextBlockStopsTheFec(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        tnc.forget();
        lostBlock = 2;
        IOException e = assertThrows(IOException.class, () -> driver.sendFec(LONG_TEXT, NORMAL));
        assertFalse(e instanceof StillSending, e.toString());
        List<String> sent = sent();
        assertEquals(List.of("TC", "RC"), sent.subList(3, 5));
        assertFalse(mode.equals("PD"));
        await(() -> mode.equals("PN"));
    }

    @ParameterizedTest
    @EnumSource
    void aLostAnswerToTheFecCommandStopsIt(Tnc which) throws Exception {
        connect(which);
        lost.put("PD", 1);
        assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertEquals(List.of("PD", "TC", "RC"), sent());
        assertEquals("Pt", mode);
    }

    /** The TNC may not have got the command at all. */
    @ParameterizedTest
    @EnumSource
    void nothingIsStoppedWhenTheTncIsntInFec(Tnc which) throws Exception {
        connect(which);
        lost.put("PD", 1);
        Thread.startVirtualThread(() -> {
            while (!mode.equals("PD")) {
                pause(5);
            }
            mode = "Pt";
        });
        assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertEquals(List.of("PD"), sent());
    }

    @ParameterizedTest
    @EnumSource
    void theProgramIsToldWhenTheTncCantBeStopped(Tnc which) throws Exception {
        connect(which);
        lost.put("PD", 1);
        ignored = Integer.MAX_VALUE;
        IOException e = assertThrows(IOException.class, () -> driver.sendFec("CQ", NORMAL));
        assertInstanceOf(StillSending.class, e);
        assertTrue(e.getMessage().startsWith("The modem may still be sending. Press Abort."), e.getMessage());
        Thread.sleep(1200);
        assertEquals(List.of(), heard.only("fec"));

        ignored = 0;
        assertTrue(driver.abort(AbortWhat.FEC, NO_PROGRESS));
        await(() -> heard.only("fec").equals(List.of("fec ended")));
    }

    /** The check in Dev Tools starts FEC the same way. */
    @ParameterizedTest
    @EnumSource
    void aBugCheckThatFailsStopsTheFec(Tnc which) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        connect(which);
        lostBlock = 1;
        ModemTool tool = which.type.tools().stream().filter(t -> t.name().startsWith("PD bug")).findFirst().orElseThrow();
        JFrame[] window = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            window[0] = tool.open().apply(host);
            window[0].pack();
            WindowDriver.all(window[0]).stream().filter(JCheckBox.class::isInstance)
                    .forEach(c -> ((JCheckBox) c).setSelected(true));
            WindowDriver.all(window[0]).stream().filter(JButton.class::isInstance).forEach(c -> ((JButton) c).doClick(0));
        });
        await(() -> sent().contains("RC"));
        assertEquals("Pt", mode);
        await(() -> WindowDriver.all(window[0]).stream().anyMatch(c -> c instanceof JLabel label
                && label.getText() != null && label.getText().contains("Timeout waiting for Host data-ack")));
        SwingUtilities.invokeAndWait(window[0]::dispose);
    }

    // ---- watching FEC

    @ParameterizedTest
    @EnumSource
    void aLostPollIsntTheEndOfTheFec(Tnc which) throws Exception {
        connect(which);
        driver.sendFec("CQ", NORMAL);
        await(() -> polls() > 2);
        lost.put("OP", 1);
        Thread.sleep(3500);
        assertTrue(lost.get("OP") < 0);
        assertEquals(List.of(), heard.only("fec"));
        mode = "Pt";
        await(() -> heard.only("fec").equals(List.of("fec ended")));
        assertEquals(1, sent().stream().filter("PD"::equals).count());
    }

    private long polls() {
        return tnc.written().stream().map(PkStopsTransmittingTest::text).filter("OP"::equals).count();
    }

    // ---- a call that fails

    @ParameterizedTest
    @EnumSource
    void aLostAnswerToTheCallStopsItAndListenComesBack(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        tnc.forget();
        lost.put("PGN0BBB", 1);
        IOException e = assertThrows(IOException.class, () -> driver.call("N0BBB", false));
        assertFalse(e instanceof StillSending, e.toString());
        assertEquals(List.of("PGN0BBB", "TC", "RC"), sent().subList(0, 3));
        await(() -> mode.equals("PN"));
    }

    @ParameterizedTest
    @EnumSource
    void aRefusedCallNeedsNoStop(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        tnc.forget();
        refused = "PGN0BBB";
        assertThrows(IOException.class, () -> driver.call("N0BBB", false));
        Thread.sleep(300);
        assertEquals(List.of("PGN0BBB"), sent());
        assertEquals("PN", mode);
    }

    @ParameterizedTest
    @EnumSource
    void aFailedCallThatGoesOnCanBeCancelled(Tnc which) throws Exception {
        connect(which);
        lost.put("PGN0BBB", 1);
        ignored = Integer.MAX_VALUE;
        IOException e = assertThrows(IOException.class, () -> driver.call("N0BBB", false));
        assertInstanceOf(StillSending.class, e);
        assertTrue(e.getMessage().startsWith("The modem may still be calling."), e.getMessage());
        ignored = 0;
        driver.cancelCall();
        assertEquals("Pt", mode);
    }

    /** The call worked, so the link isn't dropped. */
    @ParameterizedTest
    @EnumSource
    void aLinkStaysThoughTheAnswerToTheCallWasLost(Tnc which) throws Exception {
        connect(which);
        lost.put("PGN0BBB", 1);
        Thread.startVirtualThread(() -> {
            pause(700);
            tnc.receive(frame(0x50, "CONNECTED to N0BBB\r\n"));
        });
        driver.call("N0BBB", false);
        assertEquals(List.of("PGN0BBB"), sent());
        assertEquals("PG", mode);
        assertEquals(List.of("up N0BBB"), heard.only("up", "down"));
    }

    // ---- cancelling a call

    @ParameterizedTest
    @EnumSource
    void aCallIsCancelledThoughAnAnswerIsLost(Tnc which) throws Exception {
        connect(which);
        driver.call("N0BBB", false);
        tnc.forget();
        lost.put("TC", 1);
        driver.cancelCall();
        assertEquals(List.of("TC", "RC"), sent());
        assertEquals("Pt", mode);
    }

    @ParameterizedTest
    @EnumSource
    void aCallThatGoesOnIsToldAndCanBeCancelledAgain(Tnc which) throws Exception {
        connect(which);
        driver.call("N0BBB", false);
        ignored = Integer.MAX_VALUE;
        assertEquals("The modem may still be calling.",
                assertThrows(IOException.class, driver::cancelCall).getMessage());
        // A real one needed two to leave FEC.
        ignored = 1;
        driver.cancelCall();
        assertEquals("Pt", mode);
    }

    @ParameterizedTest
    @EnumSource
    void aSilentTncIsntAskedForLong(Tnc which) throws Exception {
        connect(which);
        driver.call("N0BBB", false);
        tnc.forget();
        lost.putAll(Map.of("TC", 9, "RC", 9, "OP", 99));
        assertEquals("The modem doesn't answer.", assertThrows(IOException.class, driver::cancelCall).getMessage());
        assertEquals(List.of("TC", "RC"), sent());
    }

    // ---- letting the TNC go

    /** Before its settings go back, and long before Host Mode ends. */
    private void assertStoppedFirst() {
        List<String> sent = sent();
        assertEquals(List.of("TC", "RC"), sent.subList(0, 2), () -> "" + sent);
        assertEquals("HON", sent.getLast());
        assertEquals(1, sent.stream().filter("RC"::equals).count());
        assertEquals("Pt", mode);
        assertEquals(List.of(), prompts.warnings);
    }

    @ParameterizedTest
    @EnumSource
    void closingEndsACall(Tnc which) throws Exception {
        connect(which);
        driver.call("N0BBB", false);
        tnc.forget();
        driver.close(false);
        assertStoppedFirst();
    }

    @ParameterizedTest
    @EnumSource
    void closingEndsFecAndDoesntTurnListenOn(Tnc which) throws Exception {
        connect(which);
        driver.setListen(true);
        driver.sendFec(LONG_TEXT, NORMAL);
        tnc.forget();
        driver.close(true);
        assertStoppedFirst();
        assertFalse(sent().contains("PN"));
    }

    @ParameterizedTest
    @EnumSource
    void closingEndsALink(Tnc which) throws Exception {
        connect(which);
        linked();
        driver.close(false);
        assertStoppedFirst();
    }

    /** Such as a call typed in the Debug Monitor. */
    @ParameterizedTest
    @EnumSource
    void closingEndsWhatTheDriverDidntStart(Tnc which) throws Exception {
        connect(which);
        mode = "PG";
        driver.close(false);
        assertStoppedFirst();
    }

    @ParameterizedTest
    @EnumSource
    void closingSendsNoStopWhenNothingIsOnTheAir(Tnc which) throws Exception {
        connect(which);
        driver.close(false);
        assertFalse(sent().contains("TC") || sent().contains("RC"), () -> "" + sent());
        assertEquals("HON", sent().getLast());
    }

    @ParameterizedTest
    @EnumSource
    void closingWarnsWhenTheTncDoesntStop(Tnc which) throws Exception {
        connect(which);
        driver.call("N0BBB", false);
        tnc.forget();
        ignored = Integer.MAX_VALUE;
        driver.close(false);
        await(() -> prompts.warnings.size() == 1);
        assertEquals("HON", sent().getLast());
    }

    /** It would otherwise hold the TNC for its ten tries. */
    @ParameterizedTest
    @EnumSource
    void closingDoesntWaitForAnAbortThatKeepsFailing(Tnc which) throws Exception {
        connect(which);
        linked();
        ignored = 2;
        List<Boolean> down = new ArrayList<>();
        Thread abort = Thread.startVirtualThread(() -> {
            try {
                down.add(driver.abort(AbortWhat.LINK, NO_PROGRESS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        await(() -> sent().contains("TC"));
        long started = System.nanoTime();
        driver.close(false);
        assertTrue(System.nanoTime() - started < 5_000_000_000L);
        assertEquals("Pt", mode);
        abort.join(3000);
        assertEquals(List.of(false), down);
    }

    // ----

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
            return () -> {
            };
        }

        @Override
        public ModemPrompts prompts() {
            return prompts;
        }

        @Override
        public DebugLog debugLog() {
            return new DebugLog(folder);
        }
    };

    private static final AbortProgress NO_PROGRESS = new AbortProgress() {
        @Override
        public void attempted() {
        }

        @Override
        public void retrying() {
        }
    };

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 400 && !done.getAsBoolean(); i++) {
            Thread.sleep(20);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 8 s");
    }
}
