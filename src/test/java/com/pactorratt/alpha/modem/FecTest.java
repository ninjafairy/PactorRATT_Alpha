package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.FecSettings;
import com.pactorratt.alpha.modem.Fec.Cycle;
import com.pactorratt.alpha.ui.ConnectionWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The FEC choices, their popup and the CQ editor's own, with a modem that has every level. */
class FecTest {

    private static final FecMode NORMAL = new FecMode("Normal", "", true, Fec.pactor1(100, 2));
    /** Every level, with a cycle only where there is one, and fewer repeats at the top one. */
    private static final FecAbility EVERYTHING = new FecAbility(List.of(NORMAL), Stream.of(
            each(List.of(100, 200), 1, null, 5),
            each(List.of(100, 200, 400, 800), 2, Cycle.SHORT, 5),
            each(List.of(100, 200, 400, 800), 2, Cycle.LONG, 5),
            each(List.of(1, 2, 3), 3, Cycle.LONG, 2)).flatMap(s -> s).toList());

    @TempDir
    Path folder;
    private final FakeModem modem = FakeModem.able("fake");
    private AppController app;
    private ConnectionWindow window;

    private static Stream<Fec> each(List<Integer> speeds, int level, Cycle cycle, int most) {
        return speeds.stream().flatMap(speed -> IntStream.rangeClosed(1, most)
                .mapToObj(times -> new Fec(level, speed, cycle, times)));
    }

    // ---- what is saved and shown

    @Test
    void everyWayHasItsOwnNameAndIsFoundAgain() {
        for (Fec fec : EVERYTHING.custom()) {
            assertEquals(fec, EVERYTHING.customFrom(fec.saved()));
        }
        assertEquals("P2 400 LONG x3", new Fec(2, 400, Cycle.LONG, 3).saved());
        assertEquals("P-II 400, long, x3", new Fec(2, 400, Cycle.LONG, 3).label());
        assertEquals("P-I 200, x5", Fec.pactor1(200, 5).label());
        assertEquals("P-III SL3, short, x1", new Fec(3, 3, Cycle.SHORT, 1).label());
    }

    @Test
    void whatThisModemCantDoFallsBackToTheStandardWay() {
        FecAbility little = new FecAbility(List.of(NORMAL), List.of());
        Fec big = new Fec(2, 400, Cycle.LONG, 3);
        assertEquals(big, EVERYTHING.picked("Custom", big));
        assertEquals(NORMAL.fec(), little.picked("Custom", big));
        assertEquals(NORMAL.fec(), little.customFrom(big.saved()));
        assertEquals(NORMAL.fec(), EVERYTHING.picked("Fast", big));
        assertEquals(NORMAL.fec(), EVERYTHING.picked("", big));
        assertFalse(little.allows(big));
    }

    // ---- the windows

    private void start(FecAbility connected) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        modem.connectedFec = connected;
        modem.answers.countDown();
        AppConfig config = new AppConfig();
        config.setModem("fake");
        config.setPactorCallsign("N0AAA");
        ModemDrivers all = FakeModem.only(modem);
        app = new AppController(folder, new ConfigStore(folder, all), config, all);
        window = onEdt(() -> {
            List<Window> before = List.of(Window.getWindows());
            app.setListenEnabled(true);
            return Stream.of(Window.getWindows()).filter(w -> !before.contains(w))
                    .map(ConnectionWindow.class::cast).findFirst().orElseThrow();
        });
        assertFalse(texts(window).stream().anyMatch(t -> t.startsWith("Custom")), "not known before connecting");
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        // What is done with the connection on the event thread.
        onEdt(() -> null);
    }

    private void stop() throws Exception {
        onEdt(() -> {
            app.shutdown();
            window.dispose();
            return null;
        });
    }

    @Test
    void thePopupOffersOnlyWhatGoesTogether() throws Exception {
        start(EVERYTHING);
        assertTrue(texts(window).contains("Custom: P-I 100, x2"), () -> "" + texts(window));
        openPopup(window);
        assertEquals(List.of("Pactor-I", "Pactor-II", "Pactor-III"), offered("level"));
        assertEquals(List.of("100 baud", "200 baud"), offered("speed"));
        assertFalse(shown("cycle"));

        choose("level", "Pactor-II");
        assertEquals(List.of("100 baud", "200 baud", "400 baud", "800 baud"), offered("speed"));
        assertEquals(List.of("Short", "Long"), offered("cycle"));
        choose("speed", "400 baud");
        choose("cycle", "Long");
        choose("times", "4 times");
        assertTrue(texts(popup()).contains("Only stations with Pactor-II or better can read this."));

        choose("level", "Pactor-III");
        assertEquals(List.of("Speed level 1", "Speed level 2", "Speed level 3"), offered("speed"));
        assertFalse(shown("cycle"), "only long");
        assertEquals(List.of("Once", "2 times"), offered("times"));
        choose("level", "Pactor-I");
        choose("speed", "200 baud");
        choose("times", "3 times");
        press(popup(), "Save");
        await(() -> texts(window).contains("Custom: P-I 200, x3"));
        // It is saved in the same event as it is shown.
        onEdt(() -> null);

        assertEquals("P1 200 x3", app.config().modemOptions("fake").get(FecSettings.CUSTOM));
        assertEquals("P1 200 x3", new ConfigStore(folder, FakeModem.only(modem)).read().config()
                .modemOptions("fake").get(FecSettings.CUSTOM));
        // Making one picks it. A CQ keeps its own.
        assertEquals("fec P1 200 x3 hi", sentBy("Send FEC", "hi"));
        app.config().setCannedCqText("CQ");
        assertEquals("fec P1 100 x2 CQ", sentBy("CQ", ""));
        stop();
    }

    @Test
    void cancellingThePopupChangesNothing() throws Exception {
        start(EVERYTHING);
        openPopup(window);
        choose("speed", "200 baud");
        press(popup(), "Cancel");
        assertEquals("", app.config().modemOptions("fake").get(FecSettings.CUSTOM));
        assertEquals("fec P1 100 x2 hi", sentBy("Send FEC", "hi"));
        stop();
    }

    @Test
    void theCqEditorKeepsItsOwnChoice() throws Exception {
        start(EVERYTHING);
        app.config().setCannedCqText("CQ");
        onEdt(() -> {
            app.saveCustomFec(Fec.pactor1(100, 5));
            return null;
        });
        openCqEditor();
        JDialog editor = dialog("CQ");
        assertTrue(texts(editor).contains("Custom: P-I 100, x2"), () -> "" + texts(editor));
        openPopup(editor);
        choose("level", "Pactor-II");
        choose("times", "Once");
        press(popup(), "Save");
        await(() -> texts(editor).contains("Custom: P-II 100, short, x1"));
        press(editor, "Save");
        assertEquals("Custom", app.cqFecPicked());
        assertEquals("fec P2 100 SHORT x1 CQ", sentBy("CQ", ""));
        assertEquals("fec P1 100 x2 hi", sentBy("Send FEC", "hi"));

        // A modem that can't do it sends the CQ the standard way, and the choice is kept.
        modem.connectedFec = new FecAbility(List.of(NORMAL), List.of());
        modem.listener.fecChanged();
        await(() -> app.fec().custom().isEmpty());
        assertEquals("fec P1 100 x2 CQ", sentBy("CQ", ""));
        assertFalse(texts(window).stream().anyMatch(t -> t.startsWith("Custom")), () -> "" + texts(window));
        assertEquals("P2 100 SHORT x1", app.config().modemOptions("fake").get(FecSettings.CQ_CUSTOM));
        stop();
    }

    /** Before connecting there is only what every modem of its type can do. */
    @Test
    void connectingShowsWhatThisOneCanDo() throws Exception {
        start(EVERYTHING);
        await(() -> texts(window).contains("Custom: P-I 100, x2"));
        app.disconnectTnc();
        await(() -> modem.calls.contains("close"));
        onEdt(() -> null);
        assertTrue(texts(window).contains("Custom: P-I 100, x2"), "still what was last known");
        stop();
    }

    // ----

    /** Presses a button that sends, waits until the send is over, and returns what the modem was asked for. */
    private String sentBy(String button, String text) throws Exception {
        modem.calls.clear();
        if (!text.isEmpty()) {
            onEdt(() -> {
                Component buffer = named(window, "compose");
                ((javax.swing.text.JTextComponent) buffer).setText(text);
                return null;
            });
        }
        press(window, button);
        await(() -> modem.calls.stream().anyMatch(c -> c.startsWith("fec")));
        modem.listener.fecEnded();
        await(() -> !app.isFecSendInProgress());
        return modem.calls.stream().filter(c -> c.startsWith("fec")).findFirst().orElseThrow().strip();
    }

    private void openPopup(Container from) throws Exception {
        SwingUtilities.invokeLater(() -> ((AbstractButton) named(from, "changeFec")).doClick(0));
        await(() -> popup() != null && popup().isShowing());
    }

    private void openCqEditor() throws Exception {
        SwingUtilities.invokeLater(() -> {
            Component cq = button(window, "CQ");
            cq.dispatchEvent(new MouseEvent(cq, MouseEvent.MOUSE_RELEASED, 0, 0, 1, 1, 1, true, MouseEvent.BUTTON3));
        });
        await(() -> dialog("CQ") != null && dialog("CQ").isShowing());
    }

    private JDialog popup() {
        return dialog("Custom FEC");
    }

    /** One over this test's window, or over a dialog of it. Other tests run at the same time. */
    private JDialog dialog(String title) {
        for (Window w : Window.getWindows()) {
            if (w instanceof JDialog d && d.isDisplayable() && title.equals(d.getTitle())
                    && (d.getOwner() == window || d.getOwner() != null && d.getOwner().getOwner() == window)) {
                return d;
            }
        }
        return null;
    }

    private List<String> offered(String list) throws Exception {
        return onEdt(() -> {
            JComboBox<?> box = (JComboBox<?>) named(popup(), list);
            List<String> items = new ArrayList<>();
            for (int i = 0; i < box.getItemCount(); i++) {
                items.add(box.getItemAt(i).toString());
            }
            return items;
        });
    }

    private boolean shown(String list) throws Exception {
        return onEdt(() -> named(popup(), list).isVisible());
    }

    private void choose(String list, String item) throws Exception {
        int at = offered(list).indexOf(item);
        assertTrue(at >= 0, () -> "no " + item);
        onEdt(() -> {
            ((JComboBox<?>) named(popup(), list)).setSelectedIndex(at);
            return null;
        });
    }

    private static void press(Container in, String text) throws Exception {
        onEdt(() -> {
            button(in, text).doClick(0);
            return null;
        });
    }

    private static AbstractButton button(Container in, String text) {
        return all(in).filter(c -> c instanceof AbstractButton b && text.equals(b.getText()))
                .map(AbstractButton.class::cast).findFirst().orElseThrow(() -> new AssertionError("no " + text));
    }

    private static Component named(Container in, String name) {
        return all(in).filter(c -> name.equals(c.getName())).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name));
    }

    private static List<String> texts(Container in) {
        return all(in).filter(Component::isVisible).map(c -> c instanceof AbstractButton b ? b.getText()
                : c instanceof JLabel l ? l.getText() : null).filter(t -> t != null).toList();
    }

    private static Stream<Component> all(Container in) {
        return Stream.of(in.getComponents())
                .flatMap(c -> c instanceof Container inner ? Stream.concat(Stream.of(c), all(inner)) : Stream.of(c));
    }

    private static <T> T onEdt(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 5 s");
    }
}
