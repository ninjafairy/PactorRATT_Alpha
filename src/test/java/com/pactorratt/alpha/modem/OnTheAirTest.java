package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.MacroFile;
import com.pactorratt.alpha.ui.ConnectionWindow;
import com.pactorratt.alpha.ui.MainWindow;
import com.pactorratt.alpha.ui.SettingsDialog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuBar;
import javax.swing.MenuElement;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** What the windows say and allow while something is on the air, above all when stopping it fails. */
class OnTheAirTest {

    @TempDir
    Path folder;
    private final FakeModem fake = FakeModem.able("fake");
    private AppController app;
    private MainWindow main;

    @BeforeEach
    void connect() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        fake.answers.countDown();
        AppConfig config = new AppConfig();
        config.setModem("fake");
        config.setPactorCallsign("N0AAA");
        ModemDrivers all = FakeModem.only(fake);
        app = new AppController(folder, new ConfigStore(folder, all), config, all);
        main = onEdt(() -> new MainWindow(app));
        app.setMainWindow(main);
        connectAgain();
    }

    private void connectAgain() throws Exception {
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
    }

    @AfterEach
    void close() throws Exception {
        if (app == null) {
            return;
        }
        onEdt(() -> {
            app.shutdown();
            main.dispose();
            return null;
        });
    }

    // ---- closing a link's window with Abort

    @Test
    void theWindowStaysWhenItsAbortFails() throws Exception {
        ConnectionWindow arq = link("N0BBB");
        fake.abortWorks = false;
        SwingUtilities.invokeLater(() -> arq.dispatchEvent(new WindowEvent(arq, WindowEvent.WINDOW_CLOSING)));
        press("Close connection", "Abort");
        await(() -> text(arq, "transcript").getText().contains("[Abort Failure]"));
        await(() -> notice(arq).contains("failed"));
        assertTrue(arq.isShowing());
        assertTrue(app.hasActiveArq());
        assertTrue(button(arq, "Abort").isEnabled());

        fake.abortWorks = true;
        SwingUtilities.invokeLater(() -> arq.dispatchEvent(new WindowEvent(arq, WindowEvent.WINDOW_CLOSING)));
        press("Close connection", "Abort");
        await(() -> !arq.isDisplayable());
        assertFalse(app.hasActiveArq());
        assertEquals(2, count("abort LINK"));
    }

    // ---- text around a changeover

    /** The last of it can come after the turn has changed. On 2027-01-01 a PK-232 gave K, the changeover, then KK. */
    @Test
    void aChangeoverDoesNotBreakTheOtherStationsLine() throws Exception {
        ConnectionWindow arq = link("N0BBB");
        fake.listener.stateChanged(turn(LinkState.Role.IRS));
        fake.listener.textReceived("K");
        fake.listener.stateChanged(turn(LinkState.Role.ISS));
        await(arq::isIss);
        fake.listener.textReceived("KK\r\n");
        await(() -> shown(arq).contains("KKK\n"));

        typeAndSend(arq, "my turn");
        await(() -> shown(arq).contains("KKK\nmy turn\n"));
    }

    /** The same with own text that waited. On 2027-01-01 it was shown in the middle of the other station's line. */
    @Test
    void textThatWaitedComesAfterTheEndOfTheOtherStationsLine() throws Exception {
        ConnectionWindow arq = link("N0BBB");
        fake.listener.stateChanged(turn(LinkState.Role.IRS));
        fake.listener.textReceived("over to ");
        typeAndSend(arq, "thanks");
        fake.listener.stateChanged(turn(LinkState.Role.ISS));
        await(() -> shown(arq).contains("over to \nthanks\n"));
        fake.listener.textReceived("yo");
        fake.listener.textReceived("u\r\n");
        await(() -> shown(arq).endsWith("over to you\nthanks\n"));
        await(() -> count("text thanks") == 1);
    }

    /** The other station took the link back, so its text comes after what was shown. */
    @Test
    void textAfterTheNextChangeoverStaysBelowTheOwnText() throws Exception {
        ConnectionWindow arq = link("N0BBB");
        fake.listener.stateChanged(turn(LinkState.Role.IRS));
        fake.listener.textReceived("over\r\n");
        typeAndSend(arq, "thanks");
        fake.listener.stateChanged(turn(LinkState.Role.ISS));
        await(() -> shown(arq).endsWith("over\nthanks\n"));
        fake.listener.stateChanged(turn(LinkState.Role.IRS));
        fake.listener.textReceived("one more thing\r\n");
        await(() -> shown(arq).endsWith("over\nthanks\none more thing\n"));
    }

    /** What this station sends still begins on a line of its own. */
    @Test
    void ownTextDoesNotGoOnInTheOtherStationsLine() throws Exception {
        ConnectionWindow arq = link("N0BBB");
        fake.listener.stateChanged(turn(LinkState.Role.IRS));
        fake.listener.textReceived("over to you");
        fake.listener.stateChanged(turn(LinkState.Role.ISS));
        await(arq::isIss);
        typeAndSend(arq, "thanks");
        await(() -> shown(arq).contains("over to you\nthanks\n"));
    }

    // ---- a call that nobody answers

    /** An SCS modem still sends its callsign in Morse then, and a new call would go wrong. */
    @Test
    void aCallIsOverWhenTheModemSaysSo() throws Exception {
        fake.noAnswerSeconds = 1;
        fake.signOffSeconds = 30;
        callNobody();
        Thread.sleep(1_500);
        assertEquals("A call to N0XXX is going out.", app.sendingWithoutLink());
        fake.listener.callFailed("DISCONNECTED fm N0XXX");
        await(() -> app.sendingWithoutLink() == null);
    }

    /** In case the modem never says so. */
    @Test
    void aCallIsOverAfterBothTimes() throws Exception {
        fake.noAnswerSeconds = 1;
        fake.signOffSeconds = 1;
        callNobody();
        Thread.sleep(1_400);
        assertEquals("A call to N0XXX is going out.", app.sendingWithoutLink());
        await(() -> app.sendingWithoutLink() == null);
    }

    private void callNobody() throws Exception {
        onEdt(() -> {
            app.requestConnect("N0XXX");
            return null;
        });
        await(() -> count("call N0XXX") == 1);
    }

    // ---- the chip

    @Test
    void theChipSaysListeningUntilTheModemIsLetGo() throws Exception {
        ConnectionWindow fec = fecWindow();
        fake.listener.stateChanged(new LinkState(LinkState.Mode.LISTEN, "listen", null, LinkState.Activity.LISTENING, null));
        await(() -> "LISTENING".equals(chip(fec)));
        fake.listener.stateChanged(LinkState.of(LinkState.Activity.TRAFFIC));
        await(() -> "TRAFFIC".equals(chip(fec)));
        fake.listener.stateChanged(LinkState.of(LinkState.Activity.LISTENING));
        await(() -> "LISTENING".equals(chip(fec)));
        onEdt(() -> {
            app.disconnectTnc();
            return null;
        });
        await(() -> "STANDBY".equals(chip(fec)));
        SwingUtilities.invokeLater(() -> fec.dispatchEvent(new WindowEvent(fec, WindowEvent.WINDOW_CLOSING)));
        await(() -> !fec.isDisplayable() && !main.isListenSelected());
        // A new one doesn't remember it either.
        assertEquals("STANDBY", chip(fecWindow()));
    }

    private static String chip(ConnectionWindow window) {
        return all(window).filter(c -> "linkStatus".equals(c.getName()))
                .map(c -> (String) ((javax.swing.JComponent) c).getClientProperty("state")).findFirst().orElseThrow();
    }

    // ---- the modem let go during a link

    @Test
    void theNextStationGetsAWindowOfItsOwn() throws Exception {
        ConnectionWindow first = link("N0BBB");
        onEdt(() -> {
            app.disconnectTnc();
            return null;
        });
        assertFalse(first.isSessionActive());
        assertFalse(app.hasActiveArq());
        assertEquals("ARQ ended — the modem was disconnected.", notice(first));

        connectAgain();
        ConnectionWindow second = link("N0CCC");
        assertNotSame(first, second);
        fake.listener.textReceived("this is N0CCC\r");
        await(() -> text(second, "transcript").getText().contains("this is N0CCC"));
        assertFalse(text(first, "transcript").getText().contains("N0CCC"));
        assertFalse(button(first, "Send").isEnabled());
        onEdt(() -> {
            first.dispose();
            return null;
        });
    }

    @Test
    void disconnectingTheModemAsksDuringALink() throws Exception {
        link("N0BBB");
        SwingUtilities.invokeLater(() -> menu("Disconnect").doClick(0));
        press("End the link?", "Cancel");
        assertTrue(app.isTncConnected() && app.hasActiveArq());

        SwingUtilities.invokeLater(() -> menu("Disconnect").doClick(0));
        press("End the link?", "End the link");
        await(() -> !app.isTncConnected() && !app.hasActiveArq());

        connectAgain();
        SwingUtilities.invokeLater(() -> menu("Disconnect").doClick(0));
        await(() -> !app.isTncConnected());
    }

    @Test
    void aNewModemAddressAsksDuringALink() throws Exception {
        link("N0BBB");
        SwingUtilities.invokeLater(() -> new SettingsDialog(main, app, SettingsDialog.Page.MODEM).setVisible(true));
        await(() -> dialog("Settings") != null);
        JDialog settings = dialog("Settings");
        onEdt(() -> {
            text(settings, "address").setText("elsewhere");
            return null;
        });
        SwingUtilities.invokeLater(() -> button(settings, "Save").doClick(0));
        press("End the link?", "Cancel");
        assertTrue(settings.isShowing());
        assertTrue(app.hasActiveArq());
        assertEquals("", app.config().modemOptions("fake").get(FakeModem.ADDRESS));

        SwingUtilities.invokeLater(() -> button(settings, "Save").doClick(0));
        press("End the link?", "End the link");
        await(() -> !app.isTncConnected() && !app.hasActiveArq());
        assertEquals("elsewhere", app.config().modemOptions("fake").get(FakeModem.ADDRESS));
    }

    // ---- FEC

    @Test
    void aSecondFecTextWaitsInCompose() throws Exception {
        ConnectionWindow fec = fecWindow();
        assertNull(find(fec, "Send"), "Send FEC is the only one");
        send(fec, "first");
        await(() -> text(fec, "transcript").getText().contains("first"));
        assertEquals("", text(fec, "compose").getText());
        assertFalse(button(fec, "Send FEC").isEnabled() || button(fec, "CQ").isEnabled());
        assertTrue(button(fec, "Abort").isEnabled());

        send(fec, "second");
        assertEquals("second", text(fec, "compose").getText());
        assertFalse(text(fec, "transcript").getText().contains("second"));
        fake.listener.fecEnded();
        await(() -> button(fec, "Send FEC").isEnabled());
        assertFalse(button(fec, "Abort").isEnabled());
        assertEquals("second", text(fec, "compose").getText());
        pressSendFec(fec);
        await(() -> text(fec, "transcript").getText().contains("second"));
        assertEquals("", text(fec, "compose").getText());
        assertEquals(List.of("fec P1 100 x2 first", "fec P1 100 x2 second"),
                fake.calls.stream().filter(c -> c.startsWith("fec")).toList());
    }

    /** Only Send FEC and CQ may put something on the air there. */
    @Test
    void aMacroOnlyTypesInTheFecWindow() throws Exception {
        ConnectionWindow fec = fecWindow();
        app.runMacro(fec, new MacroFile.Macro("M", List.of("typed", ">with an arrow", ">>literal arrow")));
        await(() -> notice(fec).startsWith("M — done"));
        assertEquals("typed\nwith an arrow\n>literal arrow", text(fec, "compose").getText());
        assertEquals("", text(fec, "transcript").getText());
        assertTrue(fake.calls.stream().noneMatch(c -> c.startsWith("fec") || c.startsWith("text")), () -> "" + fake.calls);
    }

    @Test
    void fecTextThatWasntTakenComesBack() throws Exception {
        ConnectionWindow fec = fecWindow();
        fake.fecFails = new IOException("no answer");
        send(fec, "CQ CQ");
        await(() -> notice(fec).contains("no answer"));
        assertEquals("CQ CQ", text(fec, "compose").getText());
        assertEquals("", text(fec, "transcript").getText());
        assertFalse(button(fec, "Abort").isEnabled());
        assertTrue(button(fec, "Send FEC").isEnabled());

        // What was typed before the modem had answered stays, below it.
        fake.fecFails = new IOException("still no answer");
        onEdt(() -> {
            button(fec, "Send FEC").doClick(0);
            text(fec, "compose").setText("more");
            return null;
        });
        await(() -> notice(fec).contains("still no answer"));
        assertEquals("CQ CQ\nmore", text(fec, "compose").getText());

        onEdt(() -> {
            app.disconnectTnc();
            return null;
        });
        pressSendFec(fec);
        assertEquals("CQ CQ\nmore", text(fec, "compose").getText());
        assertEquals("", text(fec, "transcript").getText());
        assertEquals("Send FEC — the modem is not connected.", notice(fec));
    }

    @Test
    void abortStaysOnWhileTheModemMayStillBeSending() throws Exception {
        ConnectionWindow fec = fecWindow();
        fake.fecFails = new ModemDriver.StillSending("may still be sending");
        send(fec, "CQ CQ");
        await(() -> notice(fec).contains("may still be sending"));
        assertTrue(button(fec, "Abort").isEnabled());
        assertFalse(button(fec, "Send FEC").isEnabled());
        assertEquals("CQ CQ", text(fec, "compose").getText());
        fake.listener.fecEnded();
        await(() -> !button(fec, "Abort").isEnabled());
        assertTrue(button(fec, "Send FEC").isEnabled());
    }

    // ---- a call

    @Test
    void aCancelThatFailsIsToldAndCanBeTriedAgain() throws Exception {
        onEdt(() -> {
            app.requestConnect("N0BBB");
            return null;
        });
        await(() -> fake.calls.contains("call N0BBB"));
        fake.cancelFails = new IOException("The modem doesn't answer.");
        JDialog calling = dialog("Calling");
        SwingUtilities.invokeAndWait(() -> button(calling, "Abort").doClick(0));
        press("Call (ARQ)", "OK");
        assertTrue(calling.isShowing());
        assertTrue(button(calling, "Abort").isEnabled());
        assertEquals("A call to N0BBB is going out.", app.sendingWithoutLink());

        fake.cancelFails = null;
        SwingUtilities.invokeAndWait(() -> button(main, "Cancel").doClick(0));
        await(() -> !calling.isDisplayable());
        assertNull(app.sendingWithoutLink());
        assertEquals(2, count("cancel call"));
    }

    @Test
    void aFailedCallThatMayGoOnCanBeCancelled() throws Exception {
        fake.callFails = new ModemDriver.StillSending("The modem may still be calling.");
        onEdt(() -> {
            app.requestConnect("N0BBB");
            return null;
        });
        press("Call (ARQ)", "OK");
        JDialog calling = dialog("Calling");
        assertTrue(calling != null && button(calling, "Abort").isEnabled());
        SwingUtilities.invokeAndWait(() -> button(main, "Cancel").doClick(0));
        await(() -> !calling.isDisplayable());
        assertEquals(1, count("cancel call"));

        fake.callFails = new IOException("PG failed, status=0x1");
        onEdt(() -> {
            app.requestConnect("N0BBB");
            return null;
        });
        press("Call (ARQ)", "OK");
        assertNull(app.sendingWithoutLink());
        assertNull(dialog("Calling"));
    }

    // ---- exit. Going through with it would end the tests

    @Test
    void exitAsksDuringACall() throws Exception {
        onEdt(() -> {
            app.requestConnect("!N0BBB");
            return null;
        });
        await(() -> fake.calls.contains("call N0BBB long path"));
        exit();
        assertTrue(all(dialog("Exit PactorRATT_Alpha")).anyMatch(c -> c instanceof JTextComponent said
                && "A call to N0BBB is going out. Stop it and exit?".equals(said.getText())));
        press("Exit PactorRATT_Alpha", "Cancel");
        assertEquals(0, count("cancel call"));
        assertTrue(app.isTncConnected());
        SwingUtilities.invokeAndWait(app::cancelOutboundCall);
        await(() -> app.sendingWithoutLink() == null);
    }

    @Test
    void exitTellsWhenTheFecDoesntStop() throws Exception {
        ConnectionWindow fec = fecWindow();
        send(fec, "CQ CQ");
        await(app::isFecSendInProgress);
        fake.abortWorks = false;
        exit();
        press("Exit PactorRATT_Alpha", "Stop and exit");
        await(() -> dialog("Exit PactorRATT_Alpha") != null
                && find(dialog("Exit PactorRATT_Alpha"), "Exit anyway") != null);
        press("Exit PactorRATT_Alpha", "Cancel");
        assertEquals(1, count("abort FEC"));
        assertTrue(app.isTncConnected());
    }

    // ----

    private void exit() throws Exception {
        SwingUtilities.invokeLater(() -> main.dispatchEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSING)));
        await(() -> dialog("Exit PactorRATT_Alpha") != null);
    }

    private long count(String call) {
        return fake.calls.stream().filter(call::equals).count();
    }

    private ConnectionWindow link(String peer) throws Exception {
        fake.listener.linkUp(peer, false);
        await(app::hasActiveArq);
        return app.activeArqWindow();
    }

    private static void typeAndSend(ConnectionWindow window, String text) throws Exception {
        onEdt(() -> {
            text(window, "compose").setText(text);
            button(window, "Send").doClick(0);
            return null;
        });
    }

    /** The transcript, with the line ends that Windows adds taken out. */
    private static String shown(ConnectionWindow window) {
        return text(window, "transcript").getText().replace("\r", "");
    }

    private static LinkState turn(LinkState.Role role) {
        return new LinkState(LinkState.Mode.ARQ, "Pactor ARQ", role, LinkState.Activity.IDLE, null);
    }

    private ConnectionWindow fecWindow() throws Exception {
        onEdt(() -> {
            app.setListenEnabled(true);
            return null;
        });
        return Stream.of(Window.getWindows()).filter(w -> w.isShowing() && w instanceof ConnectionWindow c
                && c.kind() == ConnectionWindow.Kind.LISTEN).map(ConnectionWindow.class::cast).findFirst().orElseThrow();
    }

    /** Types it, and presses Send FEC. */
    private static void send(ConnectionWindow fec, String what) throws Exception {
        onEdt(() -> {
            text(fec, "compose").setText(what);
            return null;
        });
        pressSendFec(fec);
    }

    private static void pressSendFec(ConnectionWindow fec) throws Exception {
        onEdt(() -> {
            button(fec, "Send FEC").doClick(0);
            return null;
        });
    }

    /** In a dialog, once it is there. Waits until that has closed. */
    private static void press(String title, String button) throws Exception {
        await(() -> dialog(title) != null && find(dialog(title), button) != null);
        JDialog asked = dialog(title);
        SwingUtilities.invokeAndWait(() -> button(asked, button).doClick(0));
        await(() -> !asked.isShowing());
    }

    private AbstractButton menu(String name) {
        JMenuBar bar = main.getJMenuBar();
        return Stream.of(bar.getSubElements()).flatMap(OnTheAirTest::items)
                .filter(i -> name.equals(i.getText())).findFirst().orElseThrow();
    }

    private static Stream<AbstractButton> items(MenuElement in) {
        Stream<AbstractButton> below = Stream.of(in.getSubElements()).flatMap(OnTheAirTest::items);
        return in instanceof AbstractButton item ? Stream.concat(Stream.of(item), below) : below;
    }

    private static JDialog dialog(String title) {
        return Stream.of(Window.getWindows())
                .filter(w -> w instanceof JDialog d && d.isShowing() && title.equals(d.getTitle()))
                .map(JDialog.class::cast).findFirst().orElse(null);
    }

    private static String notice(ConnectionWindow window) {
        return all(window).filter(c -> c instanceof JLabel && "notice".equals(c.getName()))
                .map(c -> ((JLabel) c).getText()).findFirst().orElseThrow();
    }

    private static JTextComponent text(Container in, String name) {
        return all(in).filter(c -> c instanceof JTextComponent && name.equals(c.getName()))
                .map(JTextComponent.class::cast).findFirst().orElseThrow();
    }

    private static AbstractButton button(Container in, String text) {
        AbstractButton found = find(in, text);
        assertTrue(found != null, "No button " + text);
        return found;
    }

    private static AbstractButton find(Container in, String text) {
        return all(in).filter(c -> c instanceof AbstractButton b && text.equals(b.getText()))
                .map(AbstractButton.class::cast).findFirst().orElse(null);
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

    /** Looks on the event thread, so that whatever else changes in the same event has changed too. */
    private static void await(BooleanSupplier done) throws Exception {
        for (int i = 0; i < 240 && !onEdt(done::getAsBoolean); i++) {
            Thread.sleep(25);
        }
        assertTrue(onEdt(done::getAsBoolean), "Didn't happen within 6 s");
    }
}
