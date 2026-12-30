package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemPrompts;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.function.Supplier;

/** A modem driver's messages and questions, as dialogs over the main window. */
public final class ModemPromptDialogs implements ModemPrompts {

    private static final int LONGEST_LINE = 110;
    /** In front of what goes on in the next line. */
    private static final String INDENT = "    ";

    private final Supplier<? extends Window> owner;

    public ModemPromptDialogs(Supplier<? extends Window> owner) {
        this.owner = owner;
    }

    @Override
    public void tell(String title, String message) throws InterruptedException {
        onEventThread(() -> JOptionPane.showMessageDialog(owner.get(), centered(message, 12), title,
                JOptionPane.INFORMATION_MESSAGE));
    }

    @Override
    public void warn(String title, String message) throws InterruptedException {
        onEventThread(() -> JOptionPane.showMessageDialog(owner.get(), wrapped(message), title,
                JOptionPane.WARNING_MESSAGE));
    }

    @Override
    public void notice(String title, String message, int seconds) {
        SwingUtilities.invokeLater(() -> showNotice(title, message, seconds));
    }

    @Override
    public boolean confirm(String title, String intro, String copyable, String question)
            throws InterruptedException {
        boolean[] yes = {false};
        onEventThread(() -> yes[0] = JOptionPane.YES_OPTION == JOptionPane.showConfirmDialog(owner.get(),
                confirmBody(intro, copyable, question), title,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE));
        return yes[0];
    }

    /** Not modal. OK or the countdown closes it. */
    private void showNotice(String title, String message, int seconds) {
        JDialog dialog = new JDialog(owner.get(), title, Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JButton ok = new JButton("OK (" + seconds + ")");
        JPanel buttons = new JPanel();
        buttons.setBackground(UiColors.PANEL_BG);
        buttons.add(ok);
        JPanel content = new JPanel(new BorderLayout());
        content.setBackground(UiColors.PANEL_BG);
        content.add(centered(message, 8), BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        content.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        dialog.getContentPane().add(content);
        dialog.getContentPane().setBackground(UiColors.PANEL_BG);

        int[] remaining = {seconds};
        Timer timer = new Timer(1000, e -> {
            remaining[0]--;
            if (remaining[0] <= 0) {
                dialog.dispose();
                return;
            }
            ok.setText("OK (" + remaining[0] + ")");
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                timer.start();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                timer.stop();
            }
        });
        ok.addActionListener(e -> dialog.dispose());

        dialog.pack();
        dialog.setLocationRelativeTo(owner.get());
        dialog.setVisible(true);
    }

    private static JPanel confirmBody(String intro, String copyable, String question) {
        JPanel body = new JPanel(new GridLayout(0, 1, 0, 8));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        if (!intro.isBlank()) {
            body.add(new JLabel(intro));
        }
        if (!copyable.isBlank()) {
            body.add(copyRow(copyable));
        }
        question.lines().forEach(line -> body.add(new JLabel(line)));
        JPanel wrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        wrap.add(body);
        return wrap;
    }

    private static JPanel copyRow(String text) {
        JTextField field = new JTextField(text, 36);
        field.setEditable(false);
        field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        field.selectAll();
        JButton copy = new JButton("Copy to clipboard");
        copy.addActionListener(e -> {
            field.selectAll();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            copy.setText("Copied");
        });
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.add(field, BorderLayout.CENTER);
        row.add(copy, BorderLayout.EAST);
        return row;
    }

    private static JLabel centered(String message, int bottom) {
        String html = lines(message).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\n", "<br>");
        JLabel label = new JLabel("<html><div style='text-align:center'>" + html + "</div></html>",
                SwingConstants.CENTER);
        label.setOpaque(true);
        label.setBackground(UiColors.PANEL_BG);
        label.setBorder(BorderFactory.createEmptyBorder(12, 20, bottom, 20));
        return label;
    }

    /** Swing makes a window as wide as the longest line, and why a setting can't be used can take a few sentences. */
    static String wrapped(String message) {
        StringBuilder out = new StringBuilder();
        for (String line : lines(message).split("\n", -1)) {
            String rest = line;
            int space;
            while (rest.length() > LONGEST_LINE && (space = rest.lastIndexOf(' ', LONGEST_LINE)) > INDENT.length()) {
                out.append(rest, 0, space).append('\n');
                rest = INDENT + rest.substring(space + 1);
            }
            out.append(rest).append('\n');
        }
        return out.substring(0, out.length() - 1);
    }

    private static String lines(String message) {
        return message == null ? "" : message.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static void onEventThread(Runnable dialog) throws InterruptedException {
        try {
            SwingUtilities.invokeAndWait(dialog);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("A dialog failed", e.getCause());
        }
    }
}
