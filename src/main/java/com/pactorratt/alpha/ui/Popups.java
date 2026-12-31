package com.pactorratt.alpha.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;

/**
 * Messages and questions. The title says what it is about, the text wraps, and the buttons are at the right as in every
 * other window. All of these block until the user has answered. EDT.
 */
public final class Popups {

    /** The picture beside the text. */
    enum Sign {
        NOTE("OptionPane.informationIcon"), WARNING("OptionPane.warningIcon"), ERROR("OptionPane.errorIcon");

        private final String icon;

        Sign(String icon) {
            this.icon = icon;
        }
    }

    private static final int WIDTH = 320;
    /** For more text than {@link #SHORT} characters. */
    private static final int LONG_WIDTH = 460;
    private static final int SHORT = 260;

    private Popups() {
    }

    /** @param over the window it is about, or null */
    public static void tell(Component over, String title, String text) {
        show(over, title, body(Sign.NOTE, text), "OK");
    }

    public static void warn(Component over, String title, String text) {
        show(over, title, body(Sign.WARNING, text), "OK");
    }

    /** Something went wrong. */
    public static void fail(Component over, String title, String text) {
        show(over, title, body(Sign.ERROR, text), "OK");
    }

    /**
     * @param buttons the last one is the harmless one: Enter presses it, and so do Esc and closing the window
     * @return which was pressed, from 0
     */
    public static int ask(Component over, String title, String text, String... buttons) {
        return show(over, title, body(Sign.WARNING, text), buttons);
    }

    /** Like {@link #ask}, but the other windows can still be used, so a contact in progress goes on. */
    static int askHere(Window over, String title, String text, String... buttons) {
        return show(Dialog.ModalityType.DOCUMENT_MODAL, over, title, body(Sign.WARNING, text), buttons);
    }

    /** With more than text in it. */
    static int show(Component over, String title, JComponent body, String... labels) {
        return show(Dialog.ModalityType.APPLICATION_MODAL, over, title, body, labels);
    }

    private static int show(Dialog.ModalityType blocks, Component over, String title, JComponent body, String... labels) {
        JDialog dialog = new JDialog(owner(over), title, blocks);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        int[] pressed = {labels.length - 1};
        JButton[] buttons = new JButton[labels.length];
        for (int i = 0; i < labels.length; i++) {
            int which = i;
            buttons[i] = Look.button(labels[i], () -> {
                pressed[0] = which;
                dialog.dispose();
            });
        }
        lay(dialog, body, buttons);
        JButton harmless = buttons[buttons.length - 1];
        dialog.getRootPane().setDefaultButton(harmless);
        Look.finish(dialog, over);
        harmless.requestFocusInWindow();
        dialog.setVisible(true);
        return pressed[0];
    }

    static void lay(JDialog dialog, JComponent body, JButton... buttons) {
        dialog.setLayout(new BorderLayout());
        dialog.add(body, BorderLayout.CENTER);
        dialog.add(Look.buttons(dialog, null, buttons), BorderLayout.SOUTH);
        dialog.setResizable(false);
    }

    static Window owner(Component over) {
        return over == null || over instanceof Window ? (Window) over : SwingUtilities.getWindowAncestor(over);
    }

    /** The picture, and the text beside it. */
    static JPanel body(Sign sign, String text) {
        return body(sign, text(text));
    }

    /** As wide as it needs to be, up to a limit. */
    static JTextArea text(String text) {
        String clean = text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n').strip();
        int natural = clean.lines().mapToInt(line -> new JLabel(line).getPreferredSize().width).max().orElse(0) * 21 / 20 + Look.ROUNDING;
        return Look.wrapped(clean, Math.min(natural, clean.length() > SHORT ? LONG_WIDTH : WIDTH));
    }

    static JPanel body(Sign sign, JComponent... parts) {
        JLabel picture = new JLabel(UIManager.getIcon(sign.icon));
        picture.setVerticalAlignment(SwingConstants.TOP);
        JPanel middle = new JPanel();
        middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
        middle.add(Box.createVerticalGlue());
        for (JComponent part : parts) {
            if (part != parts[0]) {
                middle.add(Box.createVerticalStrut(8));
            }
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
            middle.add(part);
        }
        middle.add(Box.createVerticalGlue());
        JPanel body = new JPanel(new BorderLayout(14, 0));
        body.setBorder(BorderFactory.createEmptyBorder(16, 16, 8, 16));
        body.add(picture, BorderLayout.WEST);
        body.add(middle, BorderLayout.CENTER);
        return body;
    }
}
