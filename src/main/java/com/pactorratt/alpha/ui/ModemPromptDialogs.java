package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemPrompts;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** A modem driver's messages and questions, as popups over the main window. */
public final class ModemPromptDialogs implements ModemPrompts {

    /** In characters. */
    private static final int LONGEST_LINE = 84;
    /** In front of what goes on in the next line. */
    private static final String INDENT = "    ";
    private static final int QUESTION_WIDTH = 400;

    private final Supplier<? extends Window> owner;

    public ModemPromptDialogs(Supplier<? extends Window> owner) {
        this.owner = owner;
    }

    @Override
    public void tell(String title, String message) throws InterruptedException {
        onEventThread(() -> Popups.tell(owner.get(), title, message));
    }

    @Override
    public void warn(String title, String message) throws InterruptedException {
        onEventThread(() -> Popups.warn(owner.get(), title, wrapped(message)));
    }

    @Override
    public void notice(String title, String message, int seconds) {
        SwingUtilities.invokeLater(() -> showNotice(title, message, seconds));
    }

    @Override
    public boolean confirm(String title, String intro, String copyable, String question)
            throws InterruptedException {
        boolean[] yes = {false};
        onEventThread(() -> yes[0] = Popups.show(owner.get(), title, question(intro, copyable, question), "Yes", "No") == 0);
        return yes[0];
    }

    /** Doesn't block. OK or the countdown closes it. */
    private void showNotice(String title, String message, int seconds) {
        JDialog dialog = new JDialog(owner.get(), title, Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        JButton ok = Look.button("OK (" + seconds + ")", dialog::dispose);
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
        Popups.lay(dialog, Popups.body(Popups.Sign.NOTE, message), ok);
        Look.finish(dialog, owner.get());
        dialog.setVisible(true);
    }

    private static JPanel question(String intro, String copyable, String question) {
        List<JComponent> parts = new ArrayList<>();
        if (!intro.isBlank()) {
            parts.add(Look.wrapped(intro, QUESTION_WIDTH));
        }
        if (!copyable.isBlank()) {
            parts.add(copyRow(copyable));
        }
        parts.add(Look.wrapped(question, QUESTION_WIDTH));
        return Popups.body(Popups.Sign.WARNING, parts.toArray(JComponent[]::new));
    }

    private static JPanel copyRow(String text) {
        // One more, or at 150 % the first letter is out of sight.
        JTextField field = new JTextField(text, Math.max(30, text.length() + 1));
        field.setEditable(false);
        field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        field.selectAll();
        JButton copy = new JButton("Copy to clipboard");
        copy.addActionListener(e -> {
            field.selectAll();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            copy.setText("Copied");
        });
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(field, BorderLayout.CENTER);
        row.add(copy, BorderLayout.EAST);
        return row;
    }

    /** Lines that go on are set in, so that a list of settings with a reason for each stays easy to read. */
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
