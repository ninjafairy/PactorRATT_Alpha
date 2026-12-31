package com.pactorratt.alpha.modem;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.onair.ReportServer;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.ui.ConnectionWindow;
import com.pactorratt.alpha.ui.MainWindow;
import com.pactorratt.alpha.ui.SettingsDialog;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.FocusEvent;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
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

/** On-air reports from the whole program, with an invented modem and a server on this computer. */
class OnAirReportsTest {

    @TempDir
    Path folder;
    private static final String REPORTS = "Show me on the list of stations on the air";

    private final FakeModem fake = FakeModem.able("fake");
    private final AppConfig config = new AppConfig();
    private final List<JsonObject> got = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private AppController app;
    private MainWindow main;

    @BeforeEach
    void startServer() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            got.add(JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject());
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        fake.answers.countDown();
        config.setModem("fake");
        config.setPactorCallsign("N0AAA");
        config.setFrequency(new Frequency(new BigDecimal("14088")));
    }

    private void start(boolean reports) throws Exception {
        config.setOnAirReports(reports);
        config.setGridSquare("dn22");
        ModemDrivers all = FakeModem.only(fake);
        app = new AppController(folder, new ConfigStore(folder, all), config, all,
                new ReportServer(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"), false));
        main = onEdt(() -> new MainWindow(app));
        app.setMainWindow(main);
        connect();
    }

    private void connect() throws InterruptedException {
        app.connectTnc();
        await(() -> app.isTncConnected() && !app.isTncBusy());
    }

    @AfterEach
    void stop() throws Exception {
        exit();
        if (server != null) {
            server.stop(0);
        }
    }

    private void exit() throws Exception {
        if (app != null) {
            onEdt(() -> {
                app.shutdown();
                main.dispose();
                return null;
            });
            app = null;
        }
    }

    /** Waits for one more, which has to be this one. */
    private JsonObject expect(int number, String activity, String center) throws InterruptedException {
        await(() -> got.size() >= number);
        JsonObject report = got.get(number - 1);
        assertEquals(activity, report.get("activity").getAsString());
        assertEquals(center, report.get("cf_khz").getAsString());
        return report;
    }

    @Test
    void theListFollowsWhatTheStationDoes() throws Exception {
        start(true);
        JsonObject first = expect(1, "Idle", "14089.5");
        assertEquals("N0AAA", first.get("callsign").getAsString());
        assertEquals("DN22mm", first.get("locator").getAsString());
        assertEquals(3, first.get("level").getAsInt());
        assertEquals("fake", first.get("modem").getAsString());
        assertFalse(first.get("simulated").getAsBoolean());
        String id = first.get("station").getAsString();
        assertTrue(id.matches("[A-Za-z0-9]{8}"), id);
        assertEquals(id, new ConfigStore(folder, FakeModem.only(fake)).read().config().getStationId());

        onEdt(() -> {
            app.setListenEnabled(true);
            app.setFrequency(new Frequency(new BigDecimal("7100")));
            app.setFrequency(new Frequency(new BigDecimal("7101")));
            return null;
        });
        expect(2, "Listening", "7102.5");

        // At once. The 5 seconds would be far too long for this.
        long started = System.nanoTime();
        ConnectionWindow fec = Stream.of(Window.getWindows()).filter(w -> w.isShowing() && w instanceof ConnectionWindow)
                .map(ConnectionWindow.class::cast).findFirst().orElseThrow();
        onEdt(() -> app.sendFec(fec, "CQ CQ", AppController.CQ_ACTION, app.cqFec(), () -> {
        }));
        expect(3, "CQ", "7102.5");
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000);
        fake.listener.fecEnded();

        fake.listener.linkUp("N0BBB", true);
        expect(4, "QSO with N0BBB", "7102.5");
        fake.listener.linkDown("the other station disconnected");
        expect(5, "Listening", "7102.5");

        exit();
        assertEquals(id, expect(6, "QRT", "7102.5").get("station").getAsString());
        assertEquals(6, got.size());
    }

    /** The list knows a station by its callsign alone. */
    @Test
    void theListOnlyGetsTheCallsign() throws Exception {
        config.setPactorCallsign("N0AAA/P");
        start(true);
        assertEquals("N0AAA/P", app.tncMycall());
        assertEquals("N0AAA", expect(1, "Idle", "14089.5").get("callsign").getAsString());
    }

    @Test
    void nothingIsSentWhileReportsAreOff() throws Exception {
        start(false);
        assertEquals("", config.getStationId());
        fake.listener.linkUp("N0BBB", false);
        await(app::hasActiveArq);
        Thread.sleep(5_500);
        fake.listener.linkDown("the other station disconnected");
        await(() -> !app.hasActiveArq());
        exit();
        assertEquals(List.of(), got);
    }

    @Test
    void theSettingsWindowAsksForTheGridSquare() throws Exception {
        start(false);
        config.setGridSquare("");
        SettingsDialog settings = openSettings();
        AbstractButton box = button(settings, REPORTS);
        JTextField grid = field(settings, "Grid square");
        assertFalse(box.isSelected());
        // Always there, so that the user sees what the reports need.
        assertTrue(grid.isShowing());
        assertFalse(grid.isEnabled());
        onEdt(() -> {
            box.doClick(0);
            return null;
        });
        await(grid::isEnabled);

        for (String wrong : new String[] {"", "ZZ22"}) {
            onEdt(() -> {
                grid.setText(wrong);
                return null;
            });
            SwingUtilities.invokeLater(() -> button(settings, "Save").doClick(0));
            await(() -> dialog("Grid square") != null);
            onEdt(() -> {
                button(dialog("Grid square"), "OK").doClick(0);
                return null;
            });
            await(() -> dialog("Grid square") == null);
            assertTrue(settings.isShowing());
            assertFalse(config.isOnAirReports());
        }

        onEdt(() -> {
            grid.setText("dn22RN");
            button(settings, "Save").doClick(0);
            return null;
        });
        await(() -> !settings.isShowing());
        assertTrue(config.isOnAirReports());
        assertEquals("DN22rn", config.getGridSquare());
        assertEquals(config.getStationId(), expect(1, "Idle", "14089.5").get("station").getAsString());

        // Off again: QRT at once, and the grid square stays for the next time.
        SettingsDialog again = openSettings();
        assertTrue(field(again, "Grid square").isEnabled());
        onEdt(() -> {
            button(again, REPORTS).doClick(0);
            return null;
        });
        await(() -> !field(again, "Grid square").isEnabled());
        onEdt(() -> {
            button(again, "Save").doClick(0);
            return null;
        });
        expect(2, "QRT", "14089.5");
        assertEquals("DN22rn", config.getGridSquare());
        exit();
        assertEquals(2, got.size());
    }

    @Test
    void theStatusBoxIsOnTheMainWindowWhileReportsAreOn() throws Exception {
        start(false);
        onEdt(() -> {
            main.setSize(640, 560);
            main.setVisible(true);
            return null;
        });
        JTextField box = all(main).filter(c -> "onAirStatus".equals(c.getName())).map(JTextField.class::cast).findFirst()
                .orElseThrow();
        assertFalse(box.isShowing());
        onEdt(() -> {
            config.setOnAirReports(true);
            app.prepareStationId();
            app.onAirSettingsSaved();
            return null;
        });
        assertTrue(box.isShowing());
        assertEquals("", expect(1, "Idle", "14089.5").get("status").getAsString());

        // What isn't allowed can't get in, and nothing goes out before it is accepted.
        JLabel hint = all(main).filter(c -> c instanceof JLabel l && "Press Enter".equals(l.getText())).map(JLabel.class::cast)
                .findFirst().orElseThrow();
        assertFalse(hint.isVisible());
        onEdt(() -> {
            box.setText("<100W> & \"dipole\", back at 20:00Z!\n" + "x".repeat(60));
            return null;
        });
        assertEquals(60, box.getText().length());
        assertTrue(box.getText().startsWith("100W  dipole, back at 20:00Z! xx"), box.getText());
        assertTrue(hint.isVisible());
        assertEquals("", config.getOnAirStatus());
        onEdt(() -> {
            box.getActionMap().get("oldStatus").actionPerformed(null);
            return null;
        });
        assertEquals("", box.getText());

        // Another window in the middle of typing accepts nothing. A click elsewhere in this one does.
        onEdt(() -> {
            box.setText("half a te");
            Stream.of(box.getFocusListeners()).forEach(l -> l.focusLost(new FocusEvent(box, FocusEvent.FOCUS_LOST, true)));
            return null;
        });
        assertEquals("", config.getOnAirStatus());
        onEdt(() -> {
            box.setText(" half a text ");
            Stream.of(box.getFocusListeners()).forEach(l -> l.focusLost(new FocusEvent(box, FocusEvent.FOCUS_LOST, false)));
            return null;
        });
        assertEquals("half a text", box.getText());
        onEdt(() -> {
            box.setText("5W + dipole");
            box.postActionEvent();
            return null;
        });
        assertFalse(hint.isVisible());
        assertEquals("5W + dipole", new ConfigStore(folder, FakeModem.only(fake)).read().config().getOnAirStatus());
        // The two within 5 seconds are one report, and it is still there at the end.
        assertEquals("5W + dipole", expect(2, "Idle", "14089.5").get("status").getAsString());
        exit();
        assertEquals("5W + dipole", expect(3, "QRT", "14089.5").get("status").getAsString());
        assertEquals(3, got.size());
    }

    private SettingsDialog openSettings() throws Exception {
        SettingsDialog made = onEdt(() -> new SettingsDialog(main, app, SettingsDialog.Page.STATION));
        SwingUtilities.invokeLater(() -> made.setVisible(true));
        await(made::isShowing);
        return made;
    }

    private static JDialog dialog(String title) {
        return Stream.of(Window.getWindows())
                .filter(w -> w instanceof JDialog d && d.isShowing() && title.equals(d.getTitle()))
                .map(JDialog.class::cast).findFirst().orElse(null);
    }

    private static AbstractButton button(Container in, String text) {
        return all(in).filter(c -> c instanceof AbstractButton b && text.equals(b.getText()))
                .map(AbstractButton.class::cast).findFirst().orElseThrow();
    }

    /** The one behind this label. */
    private static JTextField field(Container in, String label) {
        Container row = all(in).filter(c -> c instanceof JLabel l && label.equals(l.getText())).findFirst().orElseThrow()
                .getParent();
        return all(row).filter(JTextField.class::isInstance).map(JTextField.class::cast).findFirst().orElseThrow();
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
        for (int i = 0; i < 400 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
        assertTrue(done.getAsBoolean(), "Didn't happen within 10 s");
    }
}
