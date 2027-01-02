package com.pactorratt.alpha.testrig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.ui.ConnectionWindow;
import com.pactorratt.alpha.ui.MainWindow;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Works the program through its own windows, as a user would. Windows are named {@code main},
 * {@code fec}, {@code arq} (the live link, or the last one when there is none) and {@code dialog}
 * (the newest dialog, or {@code dialog:Part of its title}). Any other window, such as a tool, is
 * {@code other:Part of its title}.
 */
final class WindowDriver {

    private static final int EVENT_THREAD_TIMEOUT_SEC = 10;

    private final Supplier<AppController> controller;
    private final CaptureLog capture;

    WindowDriver(Supplier<AppController> controller, CaptureLog capture) {
        this.controller = controller;
        this.capture = capture;
    }

    JsonObject run(JsonObject request) throws Exception {
        String what = request.get("do").getAsString();
        return switch (what) {
            case "state" -> onEventThread(this::state);
            case "press" -> press(text(request, "window"), text(request, "button"));
            case "menu" -> menu(request.getAsJsonArray("path"));
            case "type" -> type(text(request, "window"), text(request, "field"), text(request, "text"));
            case "close" -> close(text(request, "window"));
            case "enter" -> enter(text(request, "window"), text(request, "field"), text(request, "text"));
            case "tune" -> tune(text(request, "khz"));
            case "parameter" -> parameter(text(request, "key"), request.has("value") ? text(request, "value") : null);
            default -> throw new IllegalArgumentException("Unknown request: " + what);
        };
    }

    private static String text(JsonObject request, String key) {
        return request.get(key).getAsString();
    }

    /**
     * Presses the button with this text. {@code A|B} takes either, for a button whose label changes.
     * Returns once the press has been handled, or has opened a modal dialog.
     */
    private JsonObject press(String window, String label) throws Exception {
        AbstractButton button = onEventThread(() -> {
            AbstractButton found = findButton(findWindow(window), label);
            if (!found.isEnabled()) {
                throw new IllegalStateException("\"" + label + "\" is disabled in " + window);
            }
            return found;
        });
        capture.action(window + ": press " + label);
        return click(button);
    }

    private JsonObject menu(JsonArray path) throws Exception {
        List<String> names = new ArrayList<>();
        for (JsonElement name : path) {
            names.add(name.getAsString());
        }
        JMenuItem item = onEventThread(() -> {
            JFrame main = (JFrame) findWindow("main");
            Container level = main.getJMenuBar();
            JMenuItem found = null;
            for (String name : names) {
                found = null;
                for (Component c : level.getComponents()) {
                    if (c instanceof JMenuItem candidate && name.equals(candidate.getText())) {
                        found = candidate;
                    }
                }
                if (found == null) {
                    throw new IllegalStateException("No menu item " + String.join(" > ", names));
                }
                if (found instanceof JMenu submenu) {
                    level = submenu.getPopupMenu();
                }
            }
            if (found == null || !found.isEnabled()) {
                throw new IllegalStateException(String.join(" > ", names) + " is disabled");
            }
            return found;
        });
        capture.action("menu: " + String.join(" > ", names));
        return click(item);
    }

    /** Posted, not called: a click that opens a modal dialog doesn't return until it closes. */
    private JsonObject click(AbstractButton button) throws Exception {
        SwingUtilities.invokeLater(() -> button.doClick(0));
        onEventThread(() -> null);
        return new JsonObject();
    }

    private JsonObject type(String window, String field, String text) throws Exception {
        capture.action(window + ": type " + field + " \"" + text + "\"");
        return onEventThread(() -> {
            for (Component c : all(findWindow(window))) {
                if (c instanceof JComboBox<?> list && field.equals(list.getName())) {
                    choose(list, text);
                    return new JsonObject();
                }
            }
            JTextComponent target = find(findWindow(window), JTextComponent.class, field);
            target.setText(text);
            return new JsonObject();
        });
    }

    /** Types it and presses Enter. */
    private JsonObject enter(String window, String field, String text) throws Exception {
        type(window, field, text);
        return onEventThread(() -> {
            find(findWindow(window), JTextField.class, field).postActionEvent();
            return new JsonObject();
        });
    }

    static void choose(JComboBox<?> list, String text) {
        for (int i = 0; i < list.getItemCount(); i++) {
            if (list.getItemAt(i).toString().equals(text)) {
                list.setSelectedIndex(i);
                return;
            }
        }
        throw new IllegalStateException("No \"" + text + "\" in " + list.getName());
    }

    /** Not through the box, which only takes a number while it has the focus. */
    private JsonObject tune(String khz) throws Exception {
        capture.action("frequency " + khz);
        return onEventThread(() -> {
            controller.get().setFrequency(new Frequency(new BigDecimal(khz)));
            return new JsonObject();
        });
    }

    /** As the settings editor does it. Returns once the modem has answered. */
    private JsonObject parameter(String key, String value) throws Exception {
        capture.action("modem setting " + key + " " + value);
        CompletableFuture<String> told = new CompletableFuture<>();
        onEventThread(() -> {
            AppController app = controller.get();
            ModemType type = app.modemType();
            ModemParameters parameters = app.modemParameters(type);
            ModemParameter parameter = parameters.all().stream().filter(p -> p.key().equals(key)).findFirst().orElseThrow();
            parameters.choose(parameter, value);
            app.modemParameterChosen(type, parameter, value, told::complete);
            return null;
        });
        JsonObject reply = new JsonObject();
        reply.addProperty("told", told.get(EVENT_THREAD_TIMEOUT_SEC, TimeUnit.SECONDS));
        return reply;
    }

    /** As if the user pressed the window's X. */
    private JsonObject close(String window) throws Exception {
        Window target = onEventThread(() -> findWindow(window));
        capture.action(window + ": close");
        SwingUtilities.invokeLater(() -> target.dispatchEvent(new WindowEvent(target, WindowEvent.WINDOW_CLOSING)));
        onEventThread(() -> null);
        return new JsonObject();
    }

    // ---- what the program shows

    private JsonObject state() {
        JsonObject state = new JsonObject();
        AppController app = controller.get();
        state.addProperty("started", app != null);
        state.addProperty("quietMillis", capture.quietMillis());
        if (app != null) {
            state.addProperty("connected", app.isTncConnected());
            state.addProperty("busy", app.isTncBusy());
            state.addProperty("mode", app.mode().name());
            state.addProperty("mycall", app.tncMycall());
            state.addProperty("xmitInhibited", app.isXmitInhibited());
            state.addProperty("fecSending", app.isFecSendInProgress());
            state.addProperty("linked", app.hasActiveArq());
        }
        JsonArray windows = new JsonArray();
        for (Window w : showing()) {
            windows.add(describe(w));
        }
        state.add("windows", windows);
        return state;
    }

    /** What it shows. On Windows, a text pane gives \r\n for each line end. */
    static String text(JTextComponent t) {
        return t.getText().replace("\r", "");
    }

    private JsonObject describe(Window w) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", kind(w));
        out.addProperty("title", title(w));
        JsonObject buttons = new JsonObject();
        JsonObject fields = new JsonObject();
        JsonArray labels = new JsonArray();
        for (Component c : all(w)) {
            if (c instanceof AbstractButton b && !plain(b.getText()).isEmpty()) {
                buttons.addProperty(plain(b.getText()),
                        (b.isEnabled() ? "on" : "off") + (b.isSelected() ? ",selected" : "")
                                + (b.isVisible() ? "" : ",hidden"));
            } else if (c instanceof JTextComponent t) {
                if (t.getName() != null) {
                    fields.addProperty(t.getName(), text(t));
                } else {
                    labels.add(t.getText());
                }
            } else if (c instanceof JLabel l && l.isVisible() && !plain(l.getText()).isEmpty()) {
                // Swing gives each line of a message the same name.
                if (l.getName() != null && !l.getName().startsWith("OptionPane.")) {
                    fields.addProperty(l.getName(), l.getText().trim());
                } else {
                    labels.add(plain(l.getText()));
                }
            } else if (c instanceof JComponent j && j.getClientProperty("state") != null) {
                fields.addProperty(j.getName(), String.valueOf(j.getClientProperty("state")));
            }
        }
        out.add("buttons", buttons);
        out.add("fields", fields);
        out.add("labels", labels);
        if (w instanceof ConnectionWindow c) {
            out.addProperty("live", c.isSessionActive());
            out.addProperty("role", c.role() == null ? "" : c.role().name());
        }
        return out;
    }

    private static String kind(Window w) {
        if (w instanceof MainWindow) {
            return "main";
        }
        if (w instanceof ConnectionWindow c) {
            return c.kind() == ConnectionWindow.Kind.ARQ ? "arq" : "fec";
        }
        return w instanceof JDialog ? "dialog" : "other";
    }

    // ---- finding things

    private Window findWindow(String name) {
        int colon = name.indexOf(':');
        String wanted = colon < 0 ? name : name.substring(0, colon);
        String titlePart = colon < 0 ? "" : name.substring(colon + 1);
        if (wanted.equals("arq") && controller.get() != null && controller.get().activeArqWindow() != null) {
            return controller.get().activeArqWindow();
        }
        Window found = null;
        for (Window w : showing()) {
            if (kind(w).equals(wanted) && title(w).contains(titlePart)) {
                found = w;
            }
        }
        if (found == null) {
            throw new IllegalStateException("No " + name + " window is open");
        }
        return found;
    }

    private static AbstractButton findButton(Window window, String label) {
        // Not List.of, whose contains(null) throws for a button without a name.
        List<String> wanted = Arrays.asList(label.split("\\|"));
        for (Component c : all(window)) {
            if (c instanceof AbstractButton b && b.isVisible()
                    && (wanted.contains(plain(b.getText())) || wanted.contains(b.getName()))) {
                return b;
            }
        }
        throw new IllegalStateException("No button \"" + label + "\" in " + title(window));
    }

    static <T extends Component> T find(Container in, Class<T> type, String name) {
        for (Component c : all(in)) {
            if (type.isInstance(c) && name.equals(c.getName())) {
                return type.cast(c);
            }
        }
        throw new IllegalStateException("No " + name + " in the window");
    }

    /** Oldest first. */
    private static List<Window> showing() {
        List<Window> out = new ArrayList<>();
        for (Window w : Window.getWindows()) {
            if (w.isVisible() && !title(w).isEmpty()) {
                out.add(w);
            }
        }
        return out;
    }

    static List<Component> all(Container in) {
        List<Component> out = new ArrayList<>();
        for (Component c : in.getComponents()) {
            out.add(c);
            if (c instanceof Container inner) {
                out.addAll(all(inner));
            }
        }
        return out;
    }

    static String title(Window w) {
        String title = w instanceof JFrame f ? f.getTitle() : w instanceof JDialog d ? d.getTitle() : "";
        return title == null ? "" : title;
    }

    /** Button and label text without its HTML. */
    static String plain(String text) {
        return text == null ? "" : text.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
    }

    private static <T> T onEventThread(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        SwingUtilities.invokeLater(task);
        try {
            return task.get(EVENT_THREAD_TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new IllegalStateException("The program's windows stopped responding");
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    }
}
