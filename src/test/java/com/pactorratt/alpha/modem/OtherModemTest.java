package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.config.MacroFile;
import com.pactorratt.alpha.ui.MainWindow;
import com.pactorratt.alpha.ui.SettingsDialog;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.util.stream.Stream;
import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.AppMode;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.ui.ConnectionWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The real controller with a modem that is nothing like a PK-232. */
class OtherModemTest {

    @TempDir
    Path folder;
    private final FakeModem fake = FakeModem.able("fake");
    private final List<String> calls = fake.calls;
    private final CountDownLatch answers = fake.answers;

    private AppController controller() {
        return controller(fake);
    }

    /** The first is the selected one. */
    private AppController controller(ModemType... modems) {
        AppConfig config = new AppConfig();
        config.setModem(modems[0].id());
        config.setPactorCallsign("N0AAA");
        ModemDrivers all = FakeModem.only(modems);
        return new AppController(folder, new ConfigStore(folder, all), config, all);
    }

    @Test
    void theListGoesByMaker() {
        assertEquals(List.of("pk232", "pk900", "ptc2", "ptc2e", "ptc2ex", "ptc2pro", "ptc2usb", "ptc3usb", "dragon", "dxp38"),
                ModemDrivers.builtIn(() -> null).types().stream().map(ModemType::id).toList());
    }

    @Test
    void connectsWithoutAComPortAndStartsCleanEachTime() throws Exception {
        answers.countDown();
        AppController app = controller();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals("N0AAA", app.tncMycall());
        assertFalse(app.isXmitInhibited());

        app.disconnectTnc();
        await(() -> calls.contains("close"));
        assertFalse(app.isTncConnected());
        assertEquals("", app.tncMycall());

        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        app.shutdown();
        assertEquals(List.of("made", "open", "close", "made", "open", "close for exit"), calls);
    }

    /** The modem gets both callsigns, and the program goes by the one for Pactor. */
    @Test
    void theModemGetsBothCallsigns() throws Exception {
        answers.countDown();
        AppConfig config = new AppConfig();
        config.setModem("fake");
        config.setCallsign("n0aaa-7");
        config.setPactorCallsign("n0aaa/p");
        fake.callsignUse = "For the test.";
        ModemDrivers all = FakeModem.only(fake);
        AppController app = new AppController(folder, new ConfigStore(folder, all), config, all);
        assertEquals("N0AAA", app.bareCallsign());
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(new OwnCalls("N0AAA-7", "N0AAA/P"), fake.own);
        assertEquals("N0AAA/P", app.tncMycall());
        assertEquals("N0AAA", app.bareCallsign());
        app.shutdown();
    }

    /** Whatever the modem, its news reaches the program, until it is let go. */
    @Test
    void newsFromTheModemSetsTheMode() throws Exception {
        answers.countDown();
        AppController app = controller();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        ModemListener modem = fake.listener;
        modem.stateChanged(new LinkState(LinkState.Mode.LISTEN, "Listening", null, null, null));
        await(() -> app.mode() == AppMode.LISTEN);
        modem.stateChanged(LinkState.of(LinkState.Activity.TRAFFIC));
        modem.textReceived("no window is open for this");
        modem.callFailed("not calling");
        modem.stateChanged(new LinkState(LinkState.Mode.FEC, "Sending", null, null, null));
        await(() -> app.mode() == AppMode.UNPROTO);
        app.disconnectTnc();
        modem.stateChanged(new LinkState(LinkState.Mode.STANDBY, "Standby", null, null, null));
        Thread.sleep(200);
        assertEquals(AppMode.UNPROTO, app.mode());
    }

    /** Every button, with a modem that has no commands in common with the PK-232. */
    @Test
    void everyButtonAsksTheModemForWhatItWants() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        answers.countDown();
        AppController app = controller();
        app.config().setCannedDisconnectText("BYE");
        app.config().setCannedHandoverText("OVER");
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(List.of("Only"), app.fec().modes().stream().map(FecMode::name).toList());
        calls.clear();

        app.requestConnect("!n0bbb");
        await(() -> calls.contains("call N0BBB long path"));
        app.cancelOutboundCall();
        await(() -> calls.contains("cancel call"));

        ConnectionWindow[] made = new ConnectionWindow[2];
        SwingUtilities.invokeAndWait(() -> {
            made[0] = new ConnectionWindow(app, ConnectionWindow.Kind.ARQ, "N0BBB");
            made[1] = new ConnectionWindow(app, ConnectionWindow.Kind.LISTEN, "Listen");
            made[0].applyLinkState(new LinkState(null, null, LinkState.Role.ISS, null, null));
        });
        ConnectionWindow arq = made[0];
        ConnectionWindow fec = made[1];
        List<String> expected = new ArrayList<>(List.of("call N0BBB long path", "cancel call"));
        List<Runnable> buttons = List.of(
                () -> app.sendOutboundChat(arq, "hello"),
                () -> app.arqDiscAfterTxClear(arq),
                () -> app.arqDiscWithText(arq),
                () -> app.arqDisconnectNow(arq),
                () -> app.arqEmergencyDisconnect(arq),
                () -> app.arqCloseDisconnect(arq),
                () -> app.beginExitGracefulDisconnect(arq),
                () -> app.arqSeize(arq),
                () -> app.arqHoAfterTxClear(arq),
                () -> app.confirmLinkAbort(arq, null),
                () -> app.sendFec(fec, "to all", "FEC", app.cqFec(), () -> {
                }));
        List<String> asks = List.of("text hello", "text , disconnect", "text BYE, disconnect", "disconnect now ",
                "disconnect now ", "disconnect now de N0AAA SK", "disconnect now ", "seize", "text , changeover",
                "abort LINK", "fec P1 100 x2 to all");
        for (int i = 0; i < buttons.size(); i++) {
            int soFar = calls.size();
            SwingUtilities.invokeAndWait(buttons.get(i));
            await(() -> calls.size() > soFar);
            expected.add(asks.get(i));
        }
        assertEquals(expected, calls);

        // The FEC buttons stay locked until the modem says so.
        assertTrue(app.isFecSendInProgress());
        fake.listener.fecEnded();
        await(() -> !app.isFecSendInProgress());
        SwingUtilities.invokeAndWait(() -> {
            arq.dispose();
            fec.dispose();
        });
        app.disconnectTnc();
    }

    // ---- what a modem can't do

    @Test
    void aModemThatCanDoLittleShowsLittle() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        FakeModem bare = FakeModem.bare("bare");
        bare.answers.countDown();
        AppController app = controller(bare);
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        SwingUtilities.invokeAndWait(() -> {
            MainWindow main = made(new MainWindow(app));
            app.setMainWindow(main);
            assertEquals(List.of("Debug settings\u2026", "Debug Monitor\u2026", "Preview ARQ window", "Preview FEC window"),
                    devTools(main));
            assertEquals(List.of("Connect", "Disconnect", "Dev Tools"), menu(main, "Modem"));
            assertFalse(shows(main, "Monitor (FEC)"));
            assertFalse(shows(main, "Long path"));
            assertTrue(shows(main, "Call (ARQ)"));
            assertFalse(shows(made(new ConnectionWindow(app, ConnectionWindow.Kind.ARQ, "N0BBB")), "Seize link"));
            ConnectionWindow fec = made(new ConnectionWindow(app, ConnectionWindow.Kind.LISTEN, "Listen"));
            for (String button : List.of("Send FEC", "CQ", "Abort", "Only")) {
                assertFalse(shows(fec, button), button);
            }
        });
        // The program doesn't try either. The fake modem notes anything it can't do.
        app.setListenEnabled(true);
        app.queryMailbox(on -> assertEquals(Boolean.FALSE, on));
        app.requestConnect("N0BBB");
        await(() -> bare.calls.contains("call N0BBB"));
        assertTrue(bare.calls.stream().noneMatch(call -> call.startsWith("ASKED FOR")), () -> "" + bare.calls);
        closeAll(app);
    }

    @Test
    void pickingAnotherModemReplacesWhatBelongedToTheLast() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        FakeModem bare = FakeModem.bare("bare");
        AppController app = controller(fake, bare);
        MainWindow[] main = new MainWindow[1];
        SwingUtilities.invokeAndWait(() -> {
            main[0] = made(new MainWindow(app));
            app.setMainWindow(main[0]);
            app.openDebugMonitor();
            app.openTool(fake.tools().getFirst());
            app.openTool(fake.tools().getFirst());
        });
        assertTrue(devTools(main[0]).contains("Fake tool\u2026"));
        assertEquals(1, open("Fake tool"));

        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog settings = made(new SettingsDialog(null, app, SettingsDialog.Page.MODEM));
            find(settings, JComboBox.class, "modem").setSelectedIndex(1);
            find(settings, JTextField.class, "address").setText("10.0.0.5");
            find(settings, JCheckBox.class, "loud").setSelected(true);
            press(settings, "Save");
        });
        assertEquals("bare", app.config().getModem());
        assertEquals("", app.config().modemOptions("fake").get(FakeModem.ADDRESS));
        assertFalse(devTools(main[0]).contains("Fake tool\u2026"));
        assertEquals(0, open("Fake tool"));
        assertEquals(1, open("TNC Debug Monitor"));

        bare.answers.countDown();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(List.of("made", "open"), bare.calls);
        assertEquals("10.0.0.5", bare.openedWith.get(FakeModem.ADDRESS));
        assertTrue(bare.openedWith.get(FakeModem.LOUD));
        closeAll(app);
    }

    /** An option that is left to the modem shows what the modem has, and that isn't taken for the user's choice. */
    @Test
    void anOptionLeftToTheModem() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AppController app = controller();
        assertEquals("", volume(app, null));
        fake.ownVolume = 15;
        assertEquals("15", volume(app, null));
        assertNull(app.config().modemOptions("fake").get(FakeModem.VOLUME));
        assertEquals("15", volume(app, "140"));
        assertEquals(140, app.config().modemOptions("fake").get(FakeModem.VOLUME));
        assertEquals("140", volume(app, "loud"));
        assertEquals(140, app.config().modemOptions("fake").get(FakeModem.VOLUME));
        // The same number as the modem's is still the user's own, once it has been set.
        assertEquals("140", volume(app, "15"));
        assertEquals(15, app.config().modemOptions("fake").get(FakeModem.VOLUME));
        assertEquals("15", volume(app, ""));
        assertNull(app.config().modemOptions("fake").get(FakeModem.VOLUME));
        ConfigStore store = new ConfigStore(folder, FakeModem.only(fake));
        assertNull(store.read().config().modemOptions("fake").get(FakeModem.VOLUME));
        assertFalse(Files.readString(store.settingsFile()).contains("volume"));
        volume(app, "90");
        ConfigStore.LoadResult read = new ConfigStore(folder, FakeModem.only(fake)).read();
        assertEquals(90, read.config().modemOptions("fake").get(FakeModem.VOLUME));
    }

    /** Opens the settings, types a volume unless it is null, and saves. @return what was shown before that */
    private String volume(AppController app, String typed) throws Exception {
        String[] shown = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog settings = made(new SettingsDialog(null, app, SettingsDialog.Page.MODEM));
            JTextField field = find(settings, JTextField.class, "volume");
            shown[0] = field.getText();
            if (typed != null) {
                field.setText(typed);
            }
            press(settings, "Save");
        });
        return shown[0];
    }

    /** Another modem can't be picked while connected, and only a change to how it is reached disconnects. */
    @Test
    void savingModemSettingsWhileConnected() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        answers.countDown();
        AppController app = controller(fake, FakeModem.bare("bare"));
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog settings = made(new SettingsDialog(null, app, SettingsDialog.Page.MODEM));
            assertFalse(find(settings, JComboBox.class, "modem").isEnabled());
            find(settings, JCheckBox.class, "loud").setSelected(true);
            press(settings, "Save");
        });
        assertTrue(app.isTncConnected());
        assertTrue(app.config().modemOptions("fake").get(FakeModem.LOUD));
        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog settings = made(new SettingsDialog(null, app, SettingsDialog.Page.MODEM));
            find(settings, JTextField.class, "address").setText("elsewhere");
            press(settings, "Save");
        });
        assertFalse(app.isTncConnected());
        await(() -> calls.contains("close"));
    }

    @Test
    void aMacroCommandForAModemThatTakesNoneStopsTheMacro() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        answers.countDown();
        AppController app = controller();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        ConnectionWindow[] window = new ConnectionWindow[1];
        SwingUtilities.invokeAndWait(() -> window[0] = made(new ConnectionWindow(app, ConnectionWindow.Kind.LISTEN, "Listen")));
        app.runMacro(window[0], new MacroFile.Macro("M", List.of("\\XO Y", "never typed")));
        JLabel notice = find(window[0], JLabel.class, "notice");
        await(() -> notice.getText().startsWith("M "));
        assertEquals("M \u2014 this modem takes no commands from macros.", notice.getText());
        assertEquals("", find(window[0], JTextComponent.class, "compose").getText());
        closeAll(app);
    }

    private static List<String> devTools(MainWindow main) {
        for (int i = 0; i < main.getJMenuBar().getMenuCount(); i++) {
            for (Component item : main.getJMenuBar().getMenu(i).getMenuComponents()) {
                if (item instanceof JMenu menu && menu.getText().equals("Dev Tools")) {
                    return shown(menu);
                }
            }
        }
        throw new AssertionError("no Dev Tools menu");
    }

    private static List<String> menu(MainWindow main, String name) {
        for (int i = 0; i < main.getJMenuBar().getMenuCount(); i++) {
            if (main.getJMenuBar().getMenu(i).getText().equals(name)) {
                return shown(main.getJMenuBar().getMenu(i));
            }
        }
        throw new AssertionError("no " + name + " menu");
    }

    private static List<String> shown(JMenu menu) {
        List<String> names = new ArrayList<>();
        for (Component item : menu.getMenuComponents()) {
            if (item instanceof JMenuItem named && item.isVisible()) {
                names.add(named.getText());
            }
        }
        return names;
    }

    /** True when a button or label with this text is there and neither it nor what holds it is hidden. */
    private static boolean shows(Container in, String text) {
        for (Component c : in.getComponents()) {
            String has = c instanceof AbstractButton b ? b.getText() : c instanceof JLabel l ? l.getText() : null;
            if (c.isVisible() && (text.equals(has) || c instanceof Container inner && shows(inner, text))) {
                return true;
            }
        }
        return false;
    }

    private static <T extends Component> T find(Container in, Class<T> type, String name) {
        return all(in).filter(c -> type.isInstance(c) && name.equals(c.getName())).map(type::cast).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name));
    }

    private static void press(Container in, String button) {
        all(in).filter(c -> c instanceof JButton b && button.equals(b.getText())).map(JButton.class::cast)
                .findFirst().orElseThrow().doClick(0);
    }

    private static Stream<Component> all(Container in) {
        return Stream.of(in.getComponents())
                .flatMap(c -> c instanceof Container inner ? Stream.concat(Stream.of(c), all(inner)) : Stream.of(c));
    }

    private static long open(String title) {
        return Stream.of(Window.getWindows())
                .filter(w -> w.isDisplayable() && w instanceof JFrame f && title.equals(f.getTitle())).count();
    }

    /** The windows this test made itself. Other tests run at the same time and have theirs. */
    private final List<Window> made = new ArrayList<>();

    private <T extends Window> T made(T window) {
        made.add(window);
        return window;
    }

    private void closeAll(AppController app) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            app.shutdown();
            made.forEach(Window::dispose);
        });
    }

    @Test
    void disconnectCancelsAConnectThatIsStillWaiting() throws Exception {
        AppController app = controller();
        app.connectTnc();
        await(() -> calls.contains("open"));
        assertTrue(app.isTncBusy());
        app.disconnectTnc();
        await(() -> !app.isTncBusy());
        answers.countDown();
        Thread.sleep(200);
        assertFalse(app.isTncConnected());
        // The answer can come in the same moment. Then the connection is closed again.
        assertTrue(calls.equals(List.of("made", "open")) || calls.equals(List.of("made", "open", "close")),
                () -> "" + calls);
    }

    // ---- the next connect waits until the last connection is cleaned up

    /** Without what is asked of a connected one. */
    private List<String> connections() {
        return calls.stream().filter(List.of("made", "open", "cleaning", "clean", "close", "close for exit")::contains)
                .toList();
    }

    @Test
    void aConnectWaitsForACancelledOne() throws Exception {
        fake.cleaning = new CountDownLatch(1);
        AppController app = controller();
        app.connectTnc();
        await(() -> calls.contains("open"));
        app.disconnectTnc();
        await(() -> calls.contains("cleaning"));
        app.connectTnc();
        assertTrue(app.isTncBusy());
        Thread.sleep(200);
        assertEquals(List.of("made", "open", "cleaning"), connections());
        answers.countDown();
        fake.cleaning.countDown();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(List.of("made", "open", "cleaning", "clean", "made", "open"), connections());
    }

    @Test
    void aConnectWaitsForADisconnect() throws Exception {
        answers.countDown();
        AppController app = controller();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        fake.cleaning = new CountDownLatch(1);
        app.disconnectTnc();
        await(() -> calls.contains("cleaning"));
        app.connectTnc();
        Thread.sleep(200);
        assertEquals(List.of("made", "open", "cleaning"), connections());
        fake.cleaning.countDown();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(List.of("made", "open", "cleaning", "clean", "close", "made", "open"), connections());
    }

    /** The waiting one can be cancelled too, and the one after it still waits. */
    @Test
    void aWaitingConnectCanBeCancelled() throws Exception {
        fake.cleaning = new CountDownLatch(1);
        AppController app = controller();
        app.connectTnc();
        await(() -> calls.contains("open"));
        app.disconnectTnc();
        await(() -> calls.contains("cleaning"));
        app.connectTnc();
        app.disconnectTnc();
        assertFalse(app.isTncBusy());
        app.connectTnc();
        Thread.sleep(200);
        assertTrue(app.isTncBusy());
        assertEquals(List.of("made", "open", "cleaning"), connections());
        answers.countDown();
        fake.cleaning.countDown();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(List.of("made", "open", "cleaning", "clean", "made", "open"), connections());
    }

    /** The first one's answer comes after it was cancelled, while the second one is waiting. */
    @Test
    void aCancelledConnectDoesNotTakeOver() throws Exception {
        fake.connectsAnyway = true;
        AppController app = controller();
        app.connectTnc();
        await(() -> calls.contains("open"));
        app.disconnectTnc();
        app.connectTnc();
        Thread.sleep(200);
        assertEquals(List.of("made", "open"), connections());
        answers.countDown();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        assertEquals(List.of("made", "open", "close", "made", "open"), connections());
    }

    @Test
    void closingTheProgramWaitsForACancelledConnect() throws Exception {
        fake.cleaning = new CountDownLatch(1);
        AppController app = controller();
        app.connectTnc();
        await(() -> calls.contains("open"));
        Thread exit = new Thread(app::shutdown);
        exit.start();
        await(() -> calls.contains("cleaning"));
        exit.join(300);
        assertTrue(exit.isAlive());
        fake.cleaning.countDown();
        exit.join(5_000);
        assertFalse(exit.isAlive());
        assertEquals(List.of("made", "open", "cleaning", "clean"), connections());
    }

    /** Disconnecting and then closing the program at once must not cut the first short. */
    @Test
    void closingTheProgramWaitsForADisconnect() throws Exception {
        answers.countDown();
        AppController app = controller();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        fake.cleaning = new CountDownLatch(1);
        app.disconnectTnc();
        await(() -> calls.contains("cleaning"));
        Thread exit = new Thread(app::shutdown);
        exit.start();
        exit.join(300);
        assertTrue(exit.isAlive());
        fake.cleaning.countDown();
        exit.join(5_000);
        assertFalse(exit.isAlive());
        assertEquals(List.of("made", "open", "cleaning", "clean", "close"), connections());
    }

    /** It may only let go of a modem that didn't connect. */
    @Test
    void closingTheDebugMonitorWhileConnectingChangesNothing() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AppController app = controller();
        List<Window> monitor = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            // Other tests run at the same time and have windows too.
            monitor.addAll(List.of(Window.getWindows()));
            app.openDebugMonitor();
            List<Window> now = new ArrayList<>(List.of(Window.getWindows()));
            now.removeAll(monitor);
            monitor.clear();
            monitor.addAll(now);
        });
        assertEquals(1, monitor.size());
        app.connectTnc();
        await(() -> calls.contains("open"));
        SwingUtilities.invokeAndWait(monitor.getFirst()::dispose);
        // It hears of that a moment later.
        SwingUtilities.invokeAndWait(() -> {
        });
        answers.countDown();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        fake.listener.linkUp("N0BBB", false);
        await(app::hasActiveArq);
        SwingUtilities.invokeAndWait(app::shutdown);
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 5 s");
    }
}
