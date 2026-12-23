package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.ui.ConnectionWindow;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

/** Puts what the program shows into the capture: windows, dialogs, notices, role and link status. */
final class WindowWatcher {

    private final CaptureLog capture;

    WindowWatcher(CaptureLog capture) {
        this.capture = capture;
    }

    void install() {
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event.getID() == WindowEvent.WINDOW_OPENED) {
                opened(((WindowEvent) event).getWindow());
            } else if (event.getID() == WindowEvent.WINDOW_CLOSED) {
                String title = WindowDriver.title(((WindowEvent) event).getWindow());
                if (!title.isEmpty()) {
                    capture.shown("closed: " + title);
                }
            }
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    private void opened(Window window) {
        String title = WindowDriver.title(window);
        if (title.isEmpty()) {
            return;
        }
        capture.shown("opened: " + title + (window instanceof JDialog ? " — " + words(window) : ""));
        if (window instanceof ConnectionWindow connection) {
            String kind = connection.kind() == ConnectionWindow.Kind.ARQ ? "arq" : "fec";
            for (String label : List.of("notice", "role")) {
                watch(kind, WindowDriver.find(window, JLabel.class, label), "text");
            }
            watch(kind, WindowDriver.find(window, JComponent.class, "linkStatus"), "state");
        }
    }

    private void watch(String kind, JComponent component, String property) {
        component.addPropertyChangeListener(property, e -> {
            String text = String.valueOf(e.getNewValue()).trim();
            if (!text.isEmpty()) {
                capture.shown(kind + " " + component.getName() + ": " + text);
            }
        });
    }

    private static String words(Window window) {
        List<String> words = new ArrayList<>();
        for (Component c : WindowDriver.all(window)) {
            String text = c instanceof JLabel l ? WindowDriver.plain(l.getText())
                    : c instanceof JTextComponent t ? t.getText() : "";
            if (text != null && !text.isBlank() && SwingUtilities.isDescendingFrom(c, window)) {
                words.add(text.strip());
            }
        }
        return String.join(" ", words);
    }
}
