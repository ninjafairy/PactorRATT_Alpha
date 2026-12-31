package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** A modem whose driver nobody has tried on a real one yet: the user is asked, and gets a log to send back. */
class UntestedModemTest {

    @TempDir
    Path folder;
    private final FakeModem fake = FakeModem.able("fake");
    private AppController app;

    @BeforeEach
    void make() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        fake.answers.countDown();
        AppConfig config = new AppConfig();
        config.setModem("fake");
        config.setPactorCallsign("N0AAA");
        ModemDrivers all = FakeModem.only(fake);
        app = new AppController(folder, new ConfigStore(folder, all), config, all);
    }

    @AfterEach
    void closeAll() throws Exception {
        if (app != null) {
            app.shutdown();
            // Only this test's. Others run at the same time and have windows too.
            SwingUtilities.invokeAndWait(() -> {
                if (question() != null) {
                    question().dispose();
                }
            });
        }
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; !done.getAsBoolean(); i++) {
            assertTrue(i < 500, "it took too long");
            Thread.sleep(20);
        }
    }

    private static Stream<Component> all(Container in) {
        return Stream.of(in.getComponents()).flatMap(c -> Stream.concat(Stream.of(c),
                c instanceof Container inner ? all(inner) : Stream.empty()));
    }

    private static JDialog question() {
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && window instanceof JDialog dialog && dialog.getTitle().equals("Untested modem")) {
                return dialog;
            }
        }
        return null;
    }

    /** @return what the question said */
    private static String answer(String button) throws Exception {
        await(() -> question() != null);
        String[] said = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            JDialog dialog = question();
            said[0] = all(dialog).filter(c -> c instanceof JTextComponent).map(c -> ((JTextComponent) c).getText())
                    .collect(Collectors.joining("\n"));
            all(dialog).filter(c -> c instanceof JButton b && button.equals(b.getText())).map(JButton.class::cast)
                    .findFirst().orElseThrow().doClick(0);
        });
        return said[0];
    }

    private List<Path> logs() throws IOException {
        Path logs = folder.resolve("config/modems/fake");
        if (!Files.isDirectory(logs)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(logs)) {
            return files.sorted().toList();
        }
    }

    @Test
    void aTestedOneIsUsedAsAlways() throws Exception {
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(null, question());
        assertEquals(List.of(), logs());
        assertEquals("Fake fake", fake.listedName());
    }

    @Test
    void sayingNoLeavesTheModemAlone() throws Exception {
        fake.tested = false;
        app.connectTnc();
        answer("No");
        await(() -> !app.isTncBusy());
        assertFalse(app.isTncConnected());
        assertEquals(List.of(), fake.calls);
        assertEquals(List.of(), logs());
    }

    @Test
    void theUserIsAskedOnceAndGetsALogOfEachConnection() throws Exception {
        fake.tested = false;
        assertEquals("Fake fake (untested)", fake.listedName());
        app.connectTnc();
        String said = answer("Yes");
        assertTrue(said.contains("The driver for the Fake fake was written from its manual."), said);
        assertTrue(said.contains(folder.resolve("config").resolve("modems").resolve("fake").toString()), said);
        await(() -> app.isTncConnected() && !app.isTncBusy());
        app.requestConnect("N0BBB");
        await(() -> fake.calls.contains("call N0BBB"));
        app.disconnectTnc();
        await(() -> fake.calls.contains("close") && !app.isTncBusy());
        List<String> log = Files.readAllLines(logs().getFirst());
        assertTrue(log.getFirst().startsWith("# PactorRATT's log of the modem Fake fake."), log.getFirst());
        assertTrue(log.stream().anyMatch(line -> line.startsWith("# Options: address=")), log.toString());
        assertTrue(log.stream().anyMatch(line -> line.endsWith("ASK  call(N0BBB, false)")), log.toString());
        // The program's own notes are in it too.
        assertTrue(log.stream().anyMatch(line -> line.contains(" --   ") && line.contains("TNC connected")), log.toString());
        assertTrue(log.getLast().endsWith("end of the log"), log.getLast());

        // The next file has a name of its own only a second later.
        Thread.sleep(1_100);
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(null, question());
        assertEquals(2, logs().size());
    }

    @Test
    void whatTheModemTurnsOutNotToHaveIsHidden() throws Exception {
        fake.missing = Set.of(Feature.LISTEN);
        assertTrue(app.hasFeature(Feature.LISTEN));
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertFalse(app.hasFeature(Feature.LISTEN));
        assertTrue(app.hasFeature(Feature.SEIZE));
        // Until a modem that has it is connected.
        app.disconnectTnc();
        await(() -> fake.calls.contains("close") && !app.isTncBusy());
        fake.missing = Set.of();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertTrue(app.hasFeature(Feature.LISTEN));
    }
}
