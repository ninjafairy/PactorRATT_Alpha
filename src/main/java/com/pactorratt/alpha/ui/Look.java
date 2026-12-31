package com.pactorratt.alpha.ui;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.stream.Stream;

/**
 * Small parts that the windows share, so that all of them look and work alike. The windows used on the air are beige,
 * and settings and popups have the grey of Windows.
 */
final class Look {

    /** The least distance between something and the edge of its window. */
    static final int EDGE = 12;
    private static final int BUTTON_WIDTH = 78;
    /** On a screen at 125 %, text can come out a pixel or two wider than Swing measures it. */
    static final int ROUNDING = 4;
    private static final String KEEPS_BACKGROUND = "keepsBackground";

    private static List<Image> icons;

    private Look() {
    }

    // ---- windows

    /** PactorRATT's icon. Every window needs it that isn't over another one. */
    static void icon(Window window) {
        if (icons == null) {
            BufferedImage logo = logo();
            // Only its P can still be read at 16 pixels.
            icons = logo == null ? List.of() : Stream.of(16, 20, 24, 32, 48)
                    .map(size -> logo.getSubimage(28, 4, 82, 82).getScaledInstance(size, size, Image.SCALE_AREA_AVERAGING))
                    .toList();
        }
        window.setIconImages(icons);
    }

    /** The whole logo, or null when it can't be read. */
    static BufferedImage logo() {
        try (InputStream in = Look.class.getResourceAsStream("/icona_120x120.jpg")) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    /** Esc then does the same as the X. */
    static <W extends Window & RootPaneContainer> void closeOnEsc(W window) {
        window.getRootPane().registerKeyboardAction(
                e -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /** Icon, Esc, the size it needs, and its place over {@code owner}. For a window that is complete. */
    static <W extends Window & RootPaneContainer> void finish(W window, Component owner) {
        icon(window);
        closeOnEsc(window);
        window.pack();
        window.setLocationRelativeTo(owner);
    }

    /**
     * The row at the bottom of a window: the main button first, all of one size, against the right edge. Enter presses
     * the first one.
     *
     * @param left something for the left edge, or null
     */
    static JPanel buttons(RootPaneContainer window, JComponent left, JButton... buttons) {
        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
        row.setBorder(BorderFactory.createEmptyBorder(8, EDGE, EDGE, EDGE));
        if (left != null) {
            row.add(left);
        }
        row.add(Box.createHorizontalGlue());
        int width = BUTTON_WIDTH;
        for (JButton button : buttons) {
            width = Math.max(width, button.getPreferredSize().width + ROUNDING);
        }
        for (int i = 0; i < buttons.length; i++) {
            if (i > 0) {
                row.add(Box.createHorizontalStrut(6));
            }
            row.add(fix(buttons[i], width));
        }
        window.getRootPane().setDefaultButton(buttons[0]);
        return row;
    }

    static JButton button(String label, Runnable action) {
        JButton button = new JButton(label);
        button.addActionListener(e -> action.run());
        return button;
    }

    // ---- backgrounds

    /** One background for all of a window that is used on the air. Call {@link #seeThrough} for what is added later. */
    static void beige(Container content) {
        content.setBackground(UiColors.PANEL_BG);
        seeThrough(content);
    }

    /** Lets the window's background through whatever is in {@code in}. */
    static void seeThrough(Container in) {
        for (Component c : in.getComponents()) {
            // A button that isn't see-through has a light rim on any color but its own.
            if (c instanceof JComponent part && part.getClientProperty(KEEPS_BACKGROUND) == null
                    && (c instanceof JPanel || c instanceof AbstractButton || c instanceof JSlider || c instanceof JScrollPane
                    || c instanceof JSplitPane)) {
                part.setOpaque(false);
            }
            if (c instanceof BasicSplitPaneDivider divider) {
                divider.setBackground(UiColors.PANEL_BG);
                divider.setBorder(null);
                for (Component arrow : divider.getComponents()) {
                    arrow.setBackground(UiColors.PANEL_BG);
                }
            }
            if (c instanceof Container inner) {
                seeThrough(inner);
            }
        }
    }

    static void keepBackground(JComponent part, Color color) {
        part.putClientProperty(KEEPS_BACKGROUND, true);
        part.setOpaque(true);
        part.setBackground(color);
    }

    // ---- parts

    /** For a menu. */
    static JMenuItem item(String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        return item;
    }

    /** Between two parts of a status row. */
    static JComponent line() {
        JComponent line = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(UiColors.LINE);
                g.fillRect(getWidth() / 2, 0, 1, getHeight());
            }
        };
        line.setPreferredSize(new Dimension(17, 14));
        return fix(line);
    }

    /** Opens a page in the user's browser. */
    static void browse(Component over, String address) {
        try {
            Desktop.getDesktop().browse(URI.create(address));
        } catch (IOException | UnsupportedOperationException e) {
            Popups.warn(over, "No browser", "This page couldn't be opened:\n" + address);
        }
    }

    /** Takes no other size than the one it asks for. */
    static <T extends JComponent> T fix(T part) {
        return fix(part, part.getPreferredSize().width);
    }

    static <T extends JComponent> T fix(T part, int width) {
        Dimension size = new Dimension(width, part.getPreferredSize().height);
        part.setPreferredSize(size);
        part.setMinimumSize(size);
        part.setMaximumSize(size);
        return part;
    }

    /** For text the user types that goes on the air. */
    static Font typed() {
        return new Font(Font.MONOSPACED, Font.PLAIN, 13);
    }

    static Font bold() {
        return UIManager.getFont("Label.font").deriveFont(Font.BOLD);
    }

    /** Looks like a label, but goes over as many lines as {@code width} needs. */
    static JTextArea wrapped(String text, int width) {
        return new Wrapped(text, width);
    }

    private static final class Wrapped extends JTextArea {

        private final int width;

        private Wrapped(String text, int width) {
            super(text);
            this.width = width;
            setEditable(false);
            setFocusable(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setOpaque(false);
            setBorder(null);
            setFont(UIManager.getFont("Label.font"));
            measure();
        }

        @Override
        public void addNotify() {
            super.addNotify();
            // Only now does it know how wide letters are on this screen, and with that where its lines end.
            measure();
        }

        /** Only with a width does it know how high it gets, and only with another one than before does it look again. */
        private void measure() {
            setPreferredSize(null);
            setSize(width + 1, Short.MAX_VALUE);
            getPreferredSize();
            setSize(width, Short.MAX_VALUE);
            // One more, or with Windows at 150 % the last line can lose the bottom of a "g".
            setPreferredSize(new Dimension(width, getPreferredSize().height + 1));
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }
    }
}
