package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.RecordingListener;
import com.pactorratt.alpha.modem.RecordingPrompts;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.modem.pk232.PdBugResults;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.util.DebugLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The PD bug check that runs by itself when the firmware is new, and what FEC can do after it. */
@Execution(ExecutionMode.CONCURRENT)
class PdCheckTest {

    private static final List<String> SAID = List.of("tell New modem firmware", "notice Modem firmware checked");
    private static final List<String> THREE = List.of("Fast", "Normal", "200 baud");
    /** What {@link SimTnc} says it is. */
    private static final String FIRMWARE = "95 09 13 C2";

    @TempDir
    Path folder;
    private SimTnc tnc = new SimTnc(SimAir.pair()[0], false);
    private final RecordingPrompts prompts = new RecordingPrompts(false);
    private final RecordingListener heard = new RecordingListener();
    private CaptureLog capture;
    private ModemDriver driver;

    @BeforeEach
    void start() throws Exception {
        capture = new CaptureLog(folder.resolve("capture.log"));
        prompts.onTell = () -> capture.action("told");
    }

    @AfterEach
    void close() throws IOException {
        driver.close(false);
        capture.close();
    }

    private void open() throws Exception {
        if (driver != null) {
            driver.close(false);
        }
        capture.action("open");
        driver = new Pk232Modem().driver(new DriverContext(new DebugLog(folder), folder,
                () -> new RigLink(port -> tnc, capture), null, note -> {
        }));
        assertTrue(driver.open(OwnCalls.onlyPactor("N0AAA"), new OptionValues(), prompts, heard).connected());
    }

    /** What was sent since the last time the driver opened, after the setup and without what puts the settings back. */
    private List<String> afterSetup() throws IOException {
        List<String> all = CaptureScript.of(Files.readString(folder.resolve("capture.log")), "N0AAA", "N0BBB");
        List<String> last = all.subList(all.lastIndexOf("== open"), all.size());
        int end = last.indexOf("cmd Pt") + 1;
        // Then the callsign is asked for.
        assertEquals("cmd settings read", last.get(end));
        return CaptureScript.withoutSetUp(last.subList(end + 1, last.size()));
    }

    private List<String> modes() {
        return driver.fec().modes().stream().map(FecMode::name).toList();
    }

    @Test
    void newFirmwareWithTheBugIsCheckedOnce() throws Exception {
        open();
        assertEquals(List.of("== told", "cmd XO", "cmd XON", "cmd PD1,3", "data 33 random characters and control",
                "cmd XOY"), afterSetup());
        assertEquals(SAID, prompts.said);
        assertTrue(tnc.mayTransmit());
        assertEquals(THREE, modes());
        assertEquals(List.of(), driver.fec().custom());
        assertThrows(IOException.class, () -> driver.sendFec("no", Fec.pactor1(200, 3)));
        assertTrue(Files.readString(folder.resolve(PdBugResults.FILE_NAME)).contains(FIRMWARE + " = bug"));

        open();
        assertEquals(List.of(), afterSetup());
        assertEquals(SAID, prompts.said);
        assertEquals(THREE, modes());
    }

    /** It could shorten the text, and the check goes by how long that takes. */
    @Test
    void compressionIsOffDuringTheCheck() throws Exception {
        open();
        List<String> all = CaptureScript.of(Files.readString(folder.resolve("capture.log")), "N0AAA", "N0BBB");
        assertTrue(all.indexOf("cmd PH1") < all.indexOf("== told"), () -> "" + all);
        assertEquals(List.of("== told", "cmd XO", "cmd XON", "cmd PH0", "cmd settings read", "cmd PD1,3",
                "data 33 random characters and control", "cmd PH1", "cmd settings read", "cmd XOY"),
                all.subList(all.indexOf("== told"), all.size()));
        assertEquals("1", tnc.settings.get("PH"));
        driver.close(false);
        assertEquals("0", tnc.settings.get("PH"));
    }

    @Test
    void firmwareWithoutTheBugGetsCustomFec() throws Exception {
        tnc.patched();
        open();
        assertEquals(SAID, prompts.said);
        assertTrue(tnc.mayTransmit());
        open();
        assertEquals(List.of(), afterSetup());
        assertEquals(List.of("Normal"), modes());
        assertEquals(10, driver.fec().custom().size());
        for (Fec how : List.of(Fec.pactor1(100, 2), Fec.pactor1(200, 3), Fec.pactor1(100, 5))) {
            long ended = heard.only("fec").size();
            driver.sendFec("hello", how);
            for (int i = 0; i < 200 && heard.only("fec").size() == ended; i++) {
                Thread.sleep(25);
            }
        }
        assertEquals(List.of("cmd PD", "data $20 hello\\r<04>", "cmd PD2,3", "data $20 hello\\r<04>",
                "cmd PD1,5", "data $20 hello\\r<04>"), afterSetup());
        assertThrows(IOException.class, () -> driver.sendFec("no", Fec.pactor1(100, 6)));
    }

    @Test
    void inhibitThatWasOnStaysOn() throws Exception {
        new PdBugResults(folder).save(FIRMWARE, PdBugResults.Result.BUG);
        open();
        driver.setTransmitInhibit(true);
        new PdBugResults(folder).save(FIRMWARE, null);
        open();
        assertEquals(List.of("== told", "cmd XO", "cmd PD1,3", "data 33 random characters and control"), afterSetup());
        assertFalse(tnc.mayTransmit());
    }

    /** Transmitting is allowed only once it is out of Listen again, as after any connect. */
    @Test
    void firmwareThatGoesToListenByItselfIsPutInStandby() throws Exception {
        tnc = new SimTnc(SimAir.pair()[0], true);
        open();
        assertEquals(List.of("cmd PD1,3", "data 33 random characters and control", "cmd Pt", "cmd XOY"),
                afterSetup().subList(3, 7));
        assertTrue(tnc.mayTransmit());
    }

    @Test
    void anUnclearAnswerIsNotKept() throws Exception {
        tnc.pdCheckTakes(1_000);
        open();
        assertEquals(SAID, prompts.said);
        assertEquals(THREE, modes());
        assertTrue(tnc.mayTransmit());
        open();
        assertEquals(4, prompts.said.size());
    }

    /** A chip patched without a new date looks like the old one, so only the check run by hand finds out. */
    @Test
    void theCheckRunByHandReplacesTheSavedResult() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        new PdBugResults(folder).save("98 08 10 C2", PdBugResults.Result.BUG);
        new PdBugResults(folder).save(FIRMWARE, PdBugResults.Result.BUG);
        tnc.patched();
        open();
        assertEquals(List.of(), prompts.said);
        assertEquals(THREE, modes());

        JFrame window = onEdt(() -> {
            JFrame made = new Pk232Modem().tools().stream().filter(t -> t.name().startsWith("PD bug")).findFirst()
                    .orElseThrow().open().apply(host);
            made.pack();
            return made;
        });
        assertEquals("PD OK", checkByHand(window));
        assertEquals(List.of("Normal"), modes());
        assertEquals(List.of("other fec"), heard.only("other"));
        String saved = Files.readString(folder.resolve(PdBugResults.FILE_NAME));
        assertTrue(saved.contains(FIRMWARE + " = ok") && !saved.contains(FIRMWARE + " = bug"), saved);
        assertTrue(saved.contains("98 08 10 C2 = bug"), saved);

        // No clear answer says nothing about the firmware, so what is known stays.
        tnc.pdCheckTakes(1_000);
        assertEquals("Unexpected Runtime", checkByHand(window));
        onEdt(() -> {
            window.dispose();
            return null;
        });
        assertEquals(saved, Files.readString(folder.resolve(PdBugResults.FILE_NAME)));
        open();
        assertEquals(List.of(), prompts.said);
        assertEquals(List.of("Normal"), modes());
    }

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

    /** Ticks the box, presses the button, and waits. @return the verdict */
    private static String checkByHand(JFrame window) throws Exception {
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
        for (int i = 0; i < 800; i++) {
            List<String> texts = onEdt(() -> WindowDriver.all(window).stream().filter(JLabel.class::isInstance)
                    .map(label -> ((JLabel) label).getText()).toList());
            for (String verdict : List.of("PD OK", "BUG PRESENT", "Unexpected Runtime")) {
                if (texts.contains(verdict)) {
                    return verdict;
                }
            }
            Thread.sleep(25);
        }
        throw new AssertionError("no verdict");
    }

    private static <T> T onEdt(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    /** Cancelling must not leave the TNC sending, or unable to send. */
    @Test
    void cancellingStopsTheCheckAndAllowsTransmitting() throws Exception {
        AtomicReference<Throwable> end = new AtomicReference<>();
        Thread connecting = new Thread(() -> {
            try {
                open();
            } catch (Throwable t) {
                end.set(t);
            }
        });
        connecting.start();
        for (int i = 0; i < 200 && tnc.mayTransmit(); i++) {
            Thread.sleep(25);
        }
        Thread.sleep(700);
        connecting.interrupt();
        connecting.join(10_000);
        assertTrue(end.get() instanceof InterruptedException, () -> "" + end.get());
        assertEquals(List.of("== told", "cmd XO", "cmd XON", "cmd PD1,3", "data 33 random characters and control",
                "cmd TC", "cmd RC", "cmd XOY", "cmd HON"), afterSetup());
        assertTrue(tnc.mayTransmit());
        assertFalse(driver.isOpen());
        assertFalse(Files.readString(folder.resolve(PdBugResults.FILE_NAME)).contains(FIRMWARE));
    }

    /** The program ended in the middle of a check, so its XMIT Inhibit is still on. */
    @Test
    void aCheckThatWasCutOffIsPutRight() throws Exception {
        new PdBugResults(folder).save(FIRMWARE, PdBugResults.Result.BUG);
        open();
        driver.setTransmitInhibit(true);
        new PdBugResults(folder).save(FIRMWARE, PdBugResults.Result.CHECKING);
        open();
        assertEquals(List.of("cmd XOY", "== told", "cmd XO", "cmd XON"), afterSetup().subList(0, 4));
        assertEquals("cmd XOY", afterSetup().getLast());
        assertTrue(tnc.mayTransmit());
        assertEquals(THREE, modes());
    }
}
