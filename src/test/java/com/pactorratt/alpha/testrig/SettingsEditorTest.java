package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.ui.SettingsDialog;
import com.pactorratt.alpha.ui.UiColors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
        config.setPactorCallsign("N0AAA");
        config.setDebugLogEnabled(true);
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
        JDialog options = opened("Settings", () -> SettingsDialog.open(null, app, SettingsDialog.Page.MODEM));
        onScreen(() -> {
            find(options, JTextField.class, "fskLevel").setText("77");
            return null;
        });
        JDialog editor = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        assertEquals(own, shown(editor, "TXDELAY", 2));
        assertEquals("the modem's own", shown(editor, "TXDELAY", 3));
        assertEquals("4", shown(editor, "TXDELAY", 4));
        assertEquals("0 – Off (set by PactorRATT)", shown(editor, "LOCK", 3));
        assertFalse(onScreen(() -> button(editor, "Restore a backup…").isEnabled()));

        JDialog delay = setting(editor, "TXDELAY");
        assertTrue(find(delay, JTextArea.class, "manual").getText().contains("Sets the TX keying delay (x times 5 ms)."));
        assertFalse(onScreen(() -> button(delay, "Use the modem's own").isEnabled()));
        onScreen(() -> {
            find(delay, JTextField.class, "value").setText("40");
            button(delay, "Save").doClick(0);
            return null;
        });
        assertTrue(delay.isShowing());
        assertEquals("TXDELAY must be 1 to 31.", find(delay, JLabel.class, "problem").getText());
        onScreen(() -> {
            find(delay, JTextField.class, "value").setText(" 9 ");
            button(delay, "Save").doClick(0);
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
            button(again, "Save").doClick(0);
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
            button(level, "Save").doClick(0);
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

    /** A click on the box, which asks first. @param answer the button in that question */
    private void tick(JDialog editor, String answer) throws Exception {
        JCheckBox unlock = find(editor, JCheckBox.class, "unlock");
        JDialog question = opened("These settings can cause trouble", () -> unlock.doClick(0));
        assertTrue(all(question).anyMatch(c -> c instanceof JTextArea said
                && said.getText().contains("What you change stays in use at every connect until you change it back.")));
        assertEquals("Cancel", onScreen(() -> question.getRootPane().getDefaultButton().getText()));
        onScreen(() -> {
            button(question, answer).doClick(0);
            return null;
        });
        // The window acts on the answer after the question is gone.
        await(() -> !question.isShowing() && unlock.isSelected() == answer.equals("Unlock"));
    }

    private Color color(JDialog editor, String key, int column) throws Exception {
        JTable table = find(editor, JTable.class, "parameters");
        return onScreen(() -> {
            // The selected row has the color of the selection.
            table.clearSelection();
            int row = row(table, key);
            return table.prepareRenderer(table.getCellRenderer(row, column), row, column).getForeground();
        });
    }

    private static boolean has(Container in, String button) {
        return all(in).anyMatch(c -> c instanceof JButton b && button.equals(b.getText()));
    }

    /** On a PK-232 there is nothing to unlock, so the window doesn't speak of it. A PK-900 has some. */
    @Test
    void theBoxIsOnlyThereForRiskySettings() throws Exception {
        for (ModemType type : List.of(new Pk232Modem(), new Pk900Modem())) {
            boolean some = type instanceof Pk900Modem;
            Path home = Files.createDirectory(folder.resolve(type.id()));
            AppConfig config = new AppConfig();
            config.setModem(type.id());
            ModemDrivers drivers = new ModemDrivers(List.of(type), () -> modem);
            AppController other = new AppController(home, new ConfigStore(home, drivers), config, drivers);
            try {
                JDialog options = opened("Settings", () -> SettingsDialog.open(null, other, SettingsDialog.Page.MODEM));
                JDialog editor = opened(type.name() + " — Settings", () -> button(options, "Edit modem settings…").doClick(0));
                assertEquals(some, all(editor).anyMatch(c -> "unlock".equals(c.getName())), type.name());
                assertEquals(some, find(editor, JLabel.class, "help").getText().contains("Unlock risky settings"), type.name());
                assertEquals(some ? "the modem's own" : "OFF (set by PactorRATT)", shown(editor, "UBIT 17", 3));
                onScreen(() -> {
                    button(editor, "Close").doClick(0);
                    options.dispose();
                    return null;
                });
                await(() -> !editor.isShowing() && !options.isShowing());
            } finally {
                other.shutdown();
            }
        }
    }

    /** Locked at first, open after the warning, and locked again in the next window. */
    @Test
    void unlockingRiskySettings() throws Exception {
        JDialog options = opened("Settings", () -> SettingsDialog.open(null, app, SettingsDialog.Page.MODEM));
        JDialog editor = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        JCheckBox unlock = find(editor, JCheckBox.class, "unlock");
        assertFalse(unlock.isSelected());
        assertEquals("4 – Pactor-III, 1400/1600 Hz (PactorRATT's default)", shown(editor, "TONES", 3));
        Color grey = color(editor, "TONES", 0);
        assertEquals(grey, color(editor, "LOCK", 0));
        assertNotEquals(grey, color(editor, "CHOBELL", 0));

        // It says why it is locked, and what it is.
        JDialog locked = setting(editor, "TONES");
        String why = find(locked, JTextArea.class, "why").getText();
        assertTrue(why.startsWith("What can go wrong: "), why);
        assertTrue(why.endsWith("To change it, tick Unlock risky settings below the list first."), why);
        assertFalse(find(locked, JTextArea.class, "manual").getText().isEmpty());
        assertFalse(has(locked, "Save"));
        assertFalse(onScreen(() -> button(locked, "Use PactorRATT's").isEnabled()));
        onScreen(() -> {
            button(locked, "Close").doClick(0);
            return null;
        });
        await(() -> !locked.isShowing());

        tick(editor, "Cancel");
        assertFalse(unlock.isSelected());
        assertEquals(grey, color(editor, "TONES", 0));
        tick(editor, "Unlock");
        assertTrue(unlock.isSelected());
        assertNotEquals(grey, color(editor, "TONES", 0));
        assertEquals(grey, color(editor, "LOCK", 0));

        JDialog tones = setting(editor, "TONES");
        assertFalse(find(tones, JTextArea.class, "why").getText().contains("tick Unlock"));
        onScreen(() -> {
            JComboBox<?> list = find(tones, JComboBox.class, "value");
            assertTrue(list.getSelectedItem().toString().startsWith("4"), list.getSelectedItem().toString());
            list.setSelectedIndex(2);
            button(tones, "Save").doClick(0);
            return null;
        });
        await(() -> !tones.isShowing() && "2".equals(modem.get("TONES")));
        assertTrue(shown(editor, "TONES", 3).toString().startsWith("2"), shown(editor, "TONES", 3).toString());

        // Never open, whatever the box says.
        JDialog never = setting(editor, "LOCK");
        assertTrue(find(never, JTextArea.class, "why").getText().startsWith("Locked: "));
        assertFalse(has(never, "Save") || has(never, "Use PactorRATT's"));
        onScreen(() -> {
            button(never, "Close").doClick(0);
            return null;
        });
        JDialog elsewhere = setting(editor, "MYCALL");
        assertEquals("It is Pactor Callsign under Settings → Program.", find(elsewhere, JTextArea.class, "why").getText());
        onScreen(() -> {
            button(elsewhere, "Close").doClick(0);
            button(editor, "Close").doClick(0);
            return null;
        });
        await(() -> !editor.isShowing());

        // The box isn't remembered. The value is, stands out, and can always go back.
        JDialog again = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        assertFalse(find(again, JCheckBox.class, "unlock").isSelected());
        assertEquals(UiColors.RISK, color(again, "TONES", 3));
        assertEquals(grey, color(again, "TONES", 0));
        app.disconnectTnc();
        await(() -> !modem.isOpen() && !app.isTncBusy());
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals("2", modem.get("TONES"));
        assertTrue(Files.readString(app.debugLog().logFile()).contains("Risky modem settings the user has changed: TONES 2"));
        JDialog back = setting(again, "TONES");
        assertFalse(has(back, "Save"));
        onScreen(() -> {
            button(back, "Use PactorRATT's").doClick(0);
            return null;
        });
        await(() -> "4".equals(modem.get("TONES")));
        assertEquals("4 – Pactor-III, 1400/1600 Hz (PactorRATT's default)", shown(again, "TONES", 3));
    }

    @Test
    void findingASetting() throws Exception {
        JDialog options = opened("Settings", () -> SettingsDialog.open(null, app, SettingsDialog.Page.MODEM));
        JDialog editor = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        JTable table = find(editor, JTable.class, "parameters");
        JTextField find = find(editor, JTextField.class, "find");
        int all = table.getRowCount();
        onScreen(() -> {
            find.setText(" Delay");
            return null;
        });
        assertTrue(table.getRowCount() < all);
        assertTrue(row(table, "TXDELAY") > 0 && row(table, "CSDELAY") > 0);
        for (int i = 0; i < table.getRowCount(); i++) {
            String key = table.getValueAt(i, 1).toString();
            assertTrue(key.isEmpty() || (table.getValueAt(i, 0) + " " + key).toLowerCase(Locale.ROOT).contains("delay"), key);
        }
        // Enter goes to the first of them, below the name of its group.
        onScreen(() -> {
            find.postActionEvent();
            return null;
        });
        assertEquals(1, table.getSelectedRow());
        onScreen(() -> {
            find.setText("no such setting");
            find.postActionEvent();
            return null;
        });
        assertEquals(0, table.getRowCount());
        onScreen(() -> {
            find.setText("");
            return null;
        });
        assertEquals(all, table.getRowCount());
    }

    /** One this PC doesn't have. */
    @SuppressWarnings("unchecked")
    private static void pickPort(JComboBox<?> ports) {
        ((JComboBox<String>) ports).addItem("COM99");
        ports.setSelectedItem("COM99");
    }

    /** As on a new installation, once there is a callsign. */
    @Test
    void theFirstConnectAsksForThePort() throws Exception {
        app.disconnectTnc();
        await(() -> !modem.isOpen() && !app.isTncBusy());
        app.config().modemOptions(Ptc2Modem.ID).set(Ptc2Modem.PORT.port, "");
        JDialog left = opened("Settings", app::connectTnc);
        assertEquals("Modem", onScreen(() -> {
            JTabbedPane pages = all(left).filter(JTabbedPane.class::isInstance).map(JTabbedPane.class::cast).findFirst().orElseThrow();
            return pages.getTitleAt(pages.getSelectedIndex());
        }));
        onScreen(() -> {
            button(left, "Cancel").doClick(0);
            return null;
        });
        await(() -> !left.isShowing());
        onScreen(() -> null);
        assertFalse(app.isTncConnected() || app.isTncBusy());

        JDialog settings = opened("Settings", app::connectTnc);
        onScreen(() -> {
            pickPort(find(settings, JComboBox.class, "comPort"));
            button(settings, "Save").doClick(0);
            return null;
        });
        await(() -> app.isTncConnected() && !app.isTncBusy());
    }

    /** It can have 249 characters, and the window goes by its widest line. */
    @Test
    void aLongConnectTextGoesOverSeveralLines() throws Exception {
        app.disconnectTnc();
        await(() -> !modem.isOpen() && !app.isTncBusy());
        String text = "The mailbox of N0CALL. ".repeat(10).strip();
        modem.set("CTEXT", text);
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        JDialog options = opened("Settings", () -> SettingsDialog.open(null, app, SettingsDialog.Page.MODEM));
        JDialog editor = opened("SCS PTC-II — Settings", () -> button(options, "Edit modem settings…").doClick(0));
        JDialog open = setting(editor, "CTEXT");
        assertTrue(all(open).anyMatch(c -> c instanceof JTextArea area && text.equals(area.getText())));
        assertTrue(open.getWidth() < 750, open.getWidth() + " wide");
    }

    /** With their values, but not that of a text, which can be personal. */
    @Test
    void theLogNamesTheRiskySettingsThatWereChanged() throws Exception {
        app.shutdown();
        Files.writeString(folder.resolve("config/modems/PTC-II/init.ini"),
                "[INIT]\nTXDELAY = 6\nCMSG = 1\nCTEXT = 73 de me\nTONES = 4\nMARK = 1500\n");
        ModemDrivers all = new ModemDrivers(List.of(new Ptc2Modem(true)), () -> modem);
        app = new AppController(folder, new ConfigStore(folder, all), app.config(), all);
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals("73 de me", modem.get("CTEXT"));
        String log = Files.readString(app.debugLog().logFile());
        assertTrue(log.contains("Risky modem settings the user has changed: CMSG 1, CTEXT, MARK 1500"), log);
        assertFalse(log.contains("73 de me"), log);
    }

    @Test
    void restoringABackup() throws Exception {
        app.disconnectTnc();
        await(() -> !modem.isOpen() && !app.isTncBusy());
        String own = modem.get("TXDELAY");
        modem.set("TXDELAY", "30");
        modem.set("CSDELAY", "30");
        JDialog options = opened("Settings", () -> SettingsDialog.open(null, app, SettingsDialog.Page.MODEM));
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
