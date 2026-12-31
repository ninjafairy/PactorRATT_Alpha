package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.ui.MainWindow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** What the main window does with a click on a station, and its Connect button. */
class StationListTest {

    @TempDir
    Path folder;
    private final FakeModem fake = FakeModem.able("fake");
    private AppController app;
    private MainWindow main;

    @BeforeEach
    void show() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        fake.answers.countDown();
        AppConfig config = new AppConfig();
        config.setModem("fake");
        config.setPactorCallsign("N0AAA");
        config.setBuddiesExpanded(true);
        ModemDrivers all = FakeModem.only(fake);
        app = new AppController(folder, new ConfigStore(folder, all), config, all);
        main = onEdt(() -> {
            MainWindow made = new MainWindow(app);
            app.setMainWindow(made);
            app.saveBuddy("N0BBB", "Bee", "");
            made.setSize(460, 600);
            made.setVisible(true);
            return made;
        });
    }

    @AfterEach
    void close() throws Exception {
        if (app != null) {
            onEdt(() -> {
                MenuSelectionManager.defaultManager().clearSelectedPath();
                app.shutdown();
                main.dispose();
                return null;
            });
        }
    }

    @Test
    void oneClickFillsInTheCallsignAndTwoCall() throws Exception {
        connect();
        click("N0BBB", 1, false);
        assertEquals("N0BBB", typed());
        assertFalse(fake.calls.contains("call N0BBB"));

        // It also works on the station that is picked already.
        onEdt(() -> {
            all(JTextField.class).filter(f -> "callsign".equals(f.getName())).findFirst().orElseThrow().setText("N0CCC");
            return null;
        });
        click("N0BBB", 1, false);
        assertEquals("N0BBB", typed());
        click("N0BBB", 2, false);
        await(() -> fake.calls.contains("call N0BBB"));
    }

    @Test
    void theMenuOfAStationStartsWithTheCall() throws Exception {
        click("N0BBB", 1, true);
        assertFalse(first().isEnabled(), "nothing to call with");
        connect();
        click("N0BBB", 1, true);
        assertEquals("Call N0BBB", first().getText());
        onEdt(() -> {
            first().doClick(0);
            return null;
        });
        await(() -> fake.calls.contains("call N0BBB"));
    }

    @Test
    void connectIsOnlyOfferedWhileTheModemIsOff() throws Exception {
        JButton connect = all(JButton.class).filter(b -> "Connect".equals(b.getText())).findFirst().orElseThrow();
        assertTrue(connect.isShowing());
        onEdt(() -> {
            connect.doClick(0);
            return null;
        });
        await(() -> app.isTncConnected() && !app.isTncBusy());
        await(() -> !connect.isShowing());
        onEdt(() -> {
            app.disconnectTnc();
            return null;
        });
        await(connect::isShowing);
    }

    // ----

    private void connect() throws Exception {
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        onEdt(() -> null);
    }

    private String typed() {
        return all(JTextField.class).filter(f -> "callsign".equals(f.getName())).findFirst().orElseThrow().getText();
    }

    /** The first line of the menu that is open. */
    private static JMenuItem first() {
        return (JMenuItem) ((JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0]).getComponent(0);
    }

    private void click(String call, int times, boolean right) throws Exception {
        onEdt(() -> {
            JTree tree = all(JTree.class).findFirst().orElseThrow();
            Rectangle at = tree.getRowBounds(row(tree, call));
            int button = right ? MouseEvent.BUTTON3 : MouseEvent.BUTTON1;
            for (int what : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                tree.dispatchEvent(new MouseEvent(tree, what, System.currentTimeMillis(), InputEvent.getMaskForButton(button),
                        at.x + 4, at.y + at.height / 2, times, right && what == MouseEvent.MOUSE_RELEASED, button));
            }
            return null;
        });
    }

    private static int row(JTree tree, String call) {
        for (int i = 0; i < tree.getRowCount(); i++) {
            if (((DefaultMutableTreeNode) tree.getPathForRow(i).getLastPathComponent()).getUserObject() instanceof Buddy buddy
                    && buddy.callsign().equals(call)) {
                return i;
            }
        }
        throw new AssertionError(call + " isn't in the list");
    }

    private <T extends Component> Stream<T> all(Class<T> kind) {
        return all(main, kind);
    }

    private static <T extends Component> Stream<T> all(Container in, Class<T> kind) {
        return Stream.of(in.getComponents()).flatMap(c -> Stream.concat(kind.isInstance(c) ? Stream.of(kind.cast(c)) : Stream.empty(),
                c instanceof Container inner ? all(inner, kind) : Stream.empty()));
    }

    private static <T> T onEdt(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 240 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 6 s");
    }
}
