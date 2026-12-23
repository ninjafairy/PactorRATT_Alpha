package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.AppMode;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
