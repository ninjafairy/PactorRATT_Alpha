package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.logging.DxKeeper;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.radio.Frequency;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The windows that ask for the user's callsigns, and where they end up. */
class CallsignWindowsTest {

    private static final String AT_START = "PactorRATT — Your callsign";
    private static final String PROBLEM = "Callsign";
    private static final ModemDrivers MODEMS = ModemDrivers.builtIn(() -> null);

    @TempDir
    Path folder;
    private final AppConfig config = new AppConfig();
    /** Other tests run at the same time and have windows too. */
    private final List<Window> made = new CopyOnWriteArrayList<>();
    private ConfigStore store;
    private AppController app;

    @BeforeEach
    void needsAScreen() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        store = new ConfigStore(folder, MODEMS);
    }

    @AfterEach
    void closeAll() throws Exception {
        SwingUtilities.invokeAndWait(() -> made.forEach(Window::dispose));
        if (app != null) {
            app.shutdown();
        }
    }

    // ---- moves

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; !done.getAsBoolean(); i++) {
            assertTrue(i < 500, "it took too long");
            Thread.sleep(20);
        }
    }

    private static <T> T onScreen(Callable<T> what) throws Exception {
        FutureTask<T> task = new FutureTask<>(what);
        SwingUtilities.invokeLater(task);
        return task.get();
    }

    private JDialog shown(String title) throws Exception {
        JDialog[] found = new JDialog[1];
        await(() -> {
            for (Window window : Window.getWindows()) {
                if (window.isShowing() && window instanceof JDialog dialog && title.equals(dialog.getTitle())) {
                    found[0] = dialog;
                }
            }
            return found[0] != null;
        });
        made.add(found[0]);
        return found[0];
    }

    private static <T extends Component> List<T> all(Container in, Class<T> kind) {
        return Stream.of(in.getComponents()).flatMap(c -> Stream.concat(kind.isInstance(c) ? Stream.of(kind.cast(c)) : Stream.empty(),
                c instanceof Container inner ? all(inner, kind).stream() : Stream.empty())).toList();
    }

    /** Whatever it opens waits for the user, so this doesn't. */
    private static void press(JDialog window, String button) {
        SwingUtilities.invokeLater(() -> all(window, JButton.class).stream().filter(b -> button.equals(b.getText())).findFirst()
                .orElseThrow().doClick(0));
    }

    private static void type(JDialog window, int field, String text) throws Exception {
        onScreen(() -> {
            all(window, JTextField.class).get(field).setText(text);
            return null;
        });
    }

    /** Reads the message about what is wrong and closes it. */
    private String problem() throws Exception {
        JDialog message = shown(PROBLEM);
        String said = onScreen(() -> all(message, JLabel.class).stream().map(JLabel::getText).filter(text -> text != null)
                .collect(Collectors.joining("\n")));
        SwingUtilities.invokeAndWait(message::dispose);
        return said;
    }

    private AppController controller() {
        app = new AppController(folder, store, config, MODEMS);
        return app;
    }

    // ---- the window at startup

    @Test
    void aNewInstallationNeedsACallsign() throws Exception {
        FutureTask<Boolean> asked = new FutureTask<>(() -> CallsignDialog.ask(config, store, MODEMS));
        SwingUtilities.invokeLater(asked);
        JDialog window = shown(AT_START);
        press(window, "OK");
        assertEquals("Enter your callsign, such as N0CALL.", problem());
        assertTrue(window.isShowing(), "it stays until there is one");
        type(window, 0, "aa6dw/aa6dw");
        assertEquals("AA6DW", onScreen(() -> all(window, JTextField.class).get(1).getText()));
        type(window, 1, "aa6dw/mobile");
        press(window, "OK");
        assertTrue(problem().startsWith("AA6DW/MOBILE can't be your Pactor Callsign."));
        type(window, 1, "aa6dw/p");
        press(window, "OK");
        assertTrue(asked.get());
        assertEquals(new OwnCalls("AA6DW/AA6DW", "AA6DW/P"), config.ownCalls());
        // At once, so the next start doesn't ask again.
        assertEquals(config.ownCalls(), new ConfigStore(folder, MODEMS).read().config().ownCalls());
    }

    @Test
    void exitGoesOnWithoutSaving() throws Exception {
        FutureTask<Boolean> asked = new FutureTask<>(() -> CallsignDialog.ask(config, store, MODEMS));
        SwingUtilities.invokeLater(asked);
        JDialog window = shown(AT_START);
        type(window, 0, "N0AAA");
        press(window, "Exit");
        assertFalse(asked.get());
        assertEquals("", config.getPactorCallsign());
        assertFalse(Files.exists(folder.resolve("config").resolve(ConfigStore.SETTINGS_FILE)));
    }

    // ---- Settings → Program

    @Test
    void theProgramSettingsRefuseWhatTheModemCanNotHave() throws Exception {
        config.setCallsign("N0AAA");
        config.setPactorCallsign("N0AAA");
        config.modemOptions(Pk232Modem.ID).set(Pk232Modem.PORT.port, "COM99");
        controller();
        SwingUtilities.invokeLater(() -> new ProgramSettingsDialog(null, app).setVisible(true));
        JDialog window = shown("Settings — Program");
        type(window, 0, "aa6dw/aa6dw");
        press(window, "Save");
        String said = problem();
        assertTrue(said.contains("MYCALL in a PK-232 is one callsign"), said);
        assertEquals("N0AAA", config.getCallsign());
        assertEquals("N0AAA", onScreen(() -> all(window, JTextField.class).get(1).getText()), "it was there from the start");
        type(window, 0, "aa6dw-7");
        type(window, 1, "aa6dw/p");
        press(window, "Save");
        await(() -> !window.isShowing());
        assertEquals(new OwnCalls("AA6DW-7", "AA6DW/P"), new ConfigStore(folder, MODEMS).read().config().ownCalls());
    }

    // ---- Settings → Modem

    /** Two callsigns are fine for a PK-900. The user hears of it now, and not only at Connect. */
    @Test
    void anotherModemThatCanNotHaveThemIsSavedAndTheUserToldSo() throws Exception {
        config.setModem("pk900");
        config.setCallsign("AA6DW/AA6DW");
        config.setPactorCallsign("AA6DW");
        controller();
        SwingUtilities.invokeLater(() -> new ModemSettingsDialog(null, app).setVisible(true));
        JDialog window = shown("Settings — Modem");
        onScreen(() -> {
            JComboBox<?> modems = all(window, JComboBox.class).getFirst();
            for (int i = 0; i < modems.getItemCount(); i++) {
                if (String.valueOf(modems.getItemAt(i)).startsWith("PK-232")) {
                    modems.setSelectedIndex(i);
                    break;
                }
            }
            all(window, JComboBox.class).stream().filter(JComboBox::isEditable).findFirst().ifPresent(port -> port.setSelectedItem("COM99"));
            return null;
        });
        press(window, "Save");
        String said = problem();
        assertTrue(said.contains("AA6DW/AA6DW can't be your Callsign."), said);
        assertTrue(said.contains("Settings → Program"), said);
        assertEquals("pk232", config.getModem());
        assertEquals("AA6DW/AA6DW", config.getCallsign());
    }

    // ---- where they go

    /** A PK-232 without a COM port says so first. */
    @Test
    void connectSaysWhatIsWrongAndLeavesTheModemAlone() throws Exception {
        config.setModem("ptc2e");
        config.setPactorCallsign("N7ML.P");
        config.modemOptions("ptc2e").set(Ptc2eModem.PORT.port, "COM99");
        controller();
        SwingUtilities.invokeLater(app::connectTnc);
        String said = problem();
        assertTrue(said.contains("N7ML.P can't be your Pactor Callsign."), said);
        assertFalse(app.isTncBusy());
        assertFalse(app.isTncConnected());
    }

    /** Logging programs know the station by its callsign alone. */
    @Test
    void theLogOnlyGetsTheCallsign() throws Exception {
        config.setCallsign("AA6DW/KJ7RBS");
        config.setPactorCallsign("ZL/K6RFK");
        config.setFrequency(new Frequency(new BigDecimal("14088")));
        controller();
        List<String> sent = new CopyOnWriteArrayList<>();
        onScreen(() -> {
            DxKeeperLogWindow window = new DxKeeperLogWindow(app, "N0BBB", Instant.now().minusSeconds(60), Instant.now(), said -> {
            }, text -> {
                sent.add(text);
                return DxKeeper.Result.SENT;
            });
            made.add(window);
            all(window, JButton.class).stream().filter(b -> "Log".equals(b.getText())).findFirst().orElseThrow().doClick(0);
            return null;
        });
        await(() -> !sent.isEmpty());
        assertTrue(sent.getFirst().contains("<STATION_CALLSIGN:5>K6RFK"), sent.getFirst());
    }
}
