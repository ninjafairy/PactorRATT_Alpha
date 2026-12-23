package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.AppMode;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.ui.ConnectionWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The real controller with a modem that is nothing like a PK-232. */
class OtherModemTest {

    @TempDir
    Path folder;
    private final List<String> calls = FakeModemDriver.calls();
    private final CountDownLatch answers = new CountDownLatch(1);

    private AppController controller() {
        AppConfig config = new AppConfig();
        config.setModem(FakeModemDriver.ID);
        config.setCallsign("N0AAA");
        return new AppController(folder, new ConfigStore(folder), config, FakeModemDriver.only(calls, answers));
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

    /** Whatever the modem, its news reaches the program, until it is let go. */
    @Test
    void newsFromTheModemSetsTheMode() throws Exception {
        answers.countDown();
        AppController app = controller();
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
        ModemListener modem = FakeModemDriver.listener;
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
        assertEquals(List.of("Only"), app.fecModes().stream().map(FecMode::name).toList());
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
                () -> app.sendFec(fec, "to all", "FEC", app.fecModes().getFirst()));
        List<String> asks = List.of("text hello", "text , disconnect", "text BYE, disconnect", "disconnect now ",
                "disconnect now ", "disconnect now de N0AAA SK", "disconnect now ", "seize", "text , changeover",
                "abort LINK", "fec Only to all");
        for (int i = 0; i < buttons.size(); i++) {
            int soFar = calls.size();
            SwingUtilities.invokeAndWait(buttons.get(i));
            await(() -> calls.size() > soFar);
            expected.add(asks.get(i));
        }
        assertEquals(expected, calls);

        // The FEC buttons stay locked until the modem says so.
        assertTrue(app.isFecSendInProgress());
        FakeModemDriver.listener.fecEnded();
        await(() -> !app.isFecSendInProgress());
        SwingUtilities.invokeAndWait(() -> {
            arq.dispose();
            fec.dispose();
        });
        app.disconnectTnc();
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
        assertEquals(List.of("made", "open"), calls);
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 5 s");
    }
}
