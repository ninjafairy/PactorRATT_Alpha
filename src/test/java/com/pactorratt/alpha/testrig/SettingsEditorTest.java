package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.ui.ModemSettingsDialog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The windows for the modem's own settings, with a simulated PTC-II behind them. */
class SettingsEditorTest {

    @TempDir
    Path folder;
    private final SimPtc2 modem = new SimPtc2(SimAir.pair()[0]);
    private AppController app;
    /** Other tests run at the same time and have windows too. */
    private final List<Window> made = new CopyOnWriteArrayList<>();

    @BeforeEach
    void connectOnce() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AppConfig config = new AppConfig();
        config.setModem(Ptc2Modem.ID);
        config.setCallsign("N0AAA");
        config.modemOptions(Ptc2Modem.ID).set(Ptc2Modem.PORT.port, "COM99");
        ModemDrivers all = new ModemDrivers(List.of(new Ptc2Modem()), () -> modem);
        app = new AppController(folder, new ConfigStore(folder, all), config, all);
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
    }

    @AfterEach
    void closeAll() throws Exception {
        if (app != null) {
            SwingUtilities.invokeAndWait(() -> made.forEach(Window::dispose));
            app.shutdown();
        }
        assertEquals(List.of(), modem.wrong);
    }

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

    /** A window that waits for the user holds up whoever opens it, so nothing here waits for that. */
    private JDialog opened(String title, Runnable open) throws Exception {
        SwingUtilities.invokeLater(open);
        JDialog[] found = new JDialog[1];
        await(() -> {
            for (Window window : Window.getWindows()) {
                if (window.isShowing() && window instanceof JDialog dialog && dialog.getTitle().startsWith(title)) {
                    found[0] = dialog;
                }
            }
            return found[0] != null;
        });
        made.add(found[0]);
        return found[0];
    }

    private static Stream<Component> all(Container in) {
        return Stream.of(in.getComponents()).flatMap(c -> Stream.concat(Stream.of(c),
                c instanceof Container inner ? all(inner) : Stream.empty()));
    }

    private static <T extends Component> T find(Container in, Class<T> type, String name) {
        return all(in).filter(c -> type.isInstance(c) && name.equals(c.getName())).map(type::cast).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name));
    }

    private static JButton button(Container in, String text) {
        return all(in).filter(c -> c instanceof JButton b && text.equals(b.getText())).map(JButton.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("no button " + text));
    }

    private static int row(JTable table, String key) {
        for (int i = 0; i < table.getRowCount(); i++) {
            if (key.equals(table.getValueAt(i, 1))) {
                return i;
            }
        }
        throw new AssertionError("no " + key);
    }

    private JDialog setting(JDialog editor, String key) throws Exception {
        JTable table = find(editor, JTable.class, "parameters");
        return opened(key, () -> {
            int row = row(table, key);
            table.setRowSelectionInterval(row, row);
            table.getActionMap().get("open").actionPerformed(null);
        });
    }

    private Object shown(JDialog editor, String key, int column) throws Exception {
        JTable table = find(editor, JTable.class, "parameters");
        return onScreen(() -> table.getValueAt(row(table, key), column));
    }

    @Test
    void changingSettingsWhileConnected() throws Exception {
        String own = modem.get("TXDELAY");
        JDialog options = opened("Settings — Modem", () -> new ModemSettingsDialog(null, app).setVisible(true));
        onScreen(() -> {
            find(options, JTextField.class, "fskLevel").setText("77");
            return null;
        });
        JDialog editor = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        assertEquals(own, shown(editor, "TXDELAY", 2));
        assertEquals("the modem's own", shown(editor, "TXDELAY", 3));
        assertEquals("4", shown(editor, "TXDELAY", 4));
        assertEquals("set by PactorRATT", shown(editor, "LOCK", 3));
        assertFalse(onScreen(() -> button(editor, "Restore a backup…").isEnabled()));

        JDialog delay = setting(editor, "TXDELAY");
        assertTrue(find(delay, JTextArea.class, "manual").getText().contains("Sets the TX keying delay (x times 5 ms)."));
        assertFalse(onScreen(() -> button(delay, "Use the modem's own").isEnabled()));
        onScreen(() -> {
            find(delay, JTextField.class, "value").setText("40");
            button(delay, "Enter").doClick(0);
            return null;
        });
        assertTrue(delay.isShowing());
        assertEquals("TXDELAY must be 1 to 31.", find(delay, JLabel.class, "problem").getText());
        onScreen(() -> {
            find(delay, JTextField.class, "value").setText(" 9 ");
            button(delay, "Enter").doClick(0);
            return null;
        });
        await(() -> !delay.isShowing() && "9".equals(modem.get("TXDELAY")));
        assertEquals("9", shown(editor, "TXDELAY", 3));
        await(() -> find(editor, JLabel.class, "status").getText().equals("TXDELAY saved. The modem has it now."));
        assertTrue(Files.readString(folder.resolve("config/modems/PTC-II/init.ini")).contains("[INIT]\r\nTXDELAY = 9"));

        // One out of a list, and Cancel.
        JDialog cycle = setting(editor, "CYCLE");
        onScreen(() -> {
            find(cycle, JComboBox.class, "value").setSelectedIndex(1);
            button(cycle, "Cancel").doClick(0);
            return null;
        });
        assertEquals("the modem's own", shown(editor, "CYCLE", 3));
        JDialog again = setting(editor, "CYCLE");
        onScreen(() -> {
            find(again, JComboBox.class, "value").setSelectedIndex(1);
            button(again, "Enter").doClick(0);
            return null;
        });
        await(() -> !again.isShowing());
        assertEquals("1 – Always long", shown(editor, "CYCLE", 3));
        await(() -> find(editor, JLabel.class, "status").getText().startsWith("CYCLE saved."));

        // Back to the modem's own.
        JDialog back = setting(editor, "TXDELAY");
        onScreen(() -> {
            button(back, "Use the modem's own").doClick(0);
            return null;
        });
        await(() -> own.equals(modem.get("TXDELAY")));
        assertEquals("the modem's own", shown(editor, "TXDELAY", 3));

        // An audio level is the same one in both windows, and what was typed in the first is still there.
        JDialog level = setting(editor, "PSKAMPL");
        onScreen(() -> {
            find(level, JTextField.class, "value").setText("140");
            button(level, "Enter").doClick(0);
            return null;
        });
        await(() -> "140".equals(modem.get("PSKAMPL")));
        onScreen(() -> {
            button(editor, "Close").doClick(0);
            return null;
        });
        await(() -> !editor.isShowing());
        assertEquals("140", onScreen(() -> find(options, JTextField.class, "pskLevel").getText()));
        assertEquals("77", find(options, JTextField.class, "fskLevel").getText());
        OptionValues saved = app.config().modemOptions(Ptc2Modem.ID);
        assertEquals(140, saved.get(Ptc2Modem.PSK_LEVEL));
        assertTrue(Files.readString(new ConfigStore(folder, new ModemDrivers(List.of(new Ptc2Modem()), () -> modem))
                .settingsFile()).contains("\"pskLevel\": 140"));
    }

    @Test
    void restoringABackup() throws Exception {
        app.disconnectTnc();
        await(() -> !modem.isOpen() && !app.isTncBusy());
        String own = modem.get("TXDELAY");
        modem.set("TXDELAY", "30");
        modem.set("CSDELAY", "30");
        JDialog options = opened("Settings — Modem", () -> new ModemSettingsDialog(null, app).setVisible(true));
        JDialog editor = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        JDialog restore = opened("SCS PTC-II — Restore", () -> button(editor, "Restore a backup…").doClick(0));
        JTable differences = find(restore, JTable.class, "differences");
        JLabel status = find(restore, JLabel.class, "status");
        assertEquals(1, find(restore, JList.class, "backups").getModel().getSize());
        assertFalse(onScreen(() -> button(restore, "Restore").isEnabled()));
        onScreen(() -> {
            button(restore, "Compare with the modem").doClick(0);
            return null;
        });
        await(() -> differences.getRowCount() == 2 && button(restore, "Restore").isEnabled());
        assertTrue(status.getText().startsWith("2 settings differ on this PTC-II 4.0, N0CALL."), status.getText());
        assertTrue(app.isTncBusy());
        assertEquals("TXDELAY – Transmit delay (x 5 ms)", differences.getValueAt(0, 1));
        assertEquals("30", differences.getValueAt(0, 2));
        assertEquals(own, differences.getValueAt(0, 3));
        onScreen(() -> {
            differences.setValueAt(false, 1, 0);
            button(restore, "Restore").doClick(0);
            return null;
        });
        await(() -> status.getText().equals("Restored 1 setting."));
        assertEquals(own, modem.get("TXDELAY"));
        assertEquals("30", modem.get("CSDELAY"));
        onScreen(() -> {
            button(restore, "Close").doClick(0);
            return null;
        });
        await(() -> !modem.isOpen() && !app.isTncBusy());
        assertFalse(modem.isInHostmode());
        // One more: what it had before that.
        assertTrue(Files.exists(folder.resolve("config/modems/PTC-II/settings-backup.2")));
    }
}
