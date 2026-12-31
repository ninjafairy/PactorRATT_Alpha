package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.MacroFile;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Window;

/** Makes a macro, or changes one. */
public final class MacroEditDialog extends JDialog {

    private static final String HELP = "A line goes to Compose. Put > in front to send it at once, or \\ in front of a modem "
            + "command. In the FEC window, a line with > goes to Compose too.";

    public static void openNew(Window owner, AppController app) {
        new MacroEditDialog(owner, app, null).setVisible(true);
    }

    public static void open(Window owner, AppController app, MacroFile.Macro macro) {
        new MacroEditDialog(owner, app, macro).setVisible(true);
    }

    /** @param macro null for a new one */
    private MacroEditDialog(Window owner, AppController app, MacroFile.Macro macro) {
        super(owner, macro == null ? "New macro" : "Edit macro", ModalityType.APPLICATION_MODAL);
        JTextField name = new JTextField(macro == null ? "" : macro.name(), 24);
        JTextArea lines = Form.area(macro == null ? "" : macro.bodyText(), 10);
        lines.setColumns(48);
        // Each line does something of its own, so a long one must not look like two.
        lines.setLineWrap(false);

        Form form = new Form(64);
        form.wide("Name", "The text on the button", name);
        form.lines("Lines", null, lines).grows();
        form.row("", null, Look.wrapped(HELP, 390));

        JButton save = Look.button("Save", () -> {
            String problem = app.saveMacro(macro == null ? null : macro.name(), name.getText(), lines.getText());
            if (problem == null) {
                dispose();
            } else {
                Popups.warn(this, "Macro not saved", problem);
            }
        });
        JButton delete = macro == null ? null : Look.button("Delete", () -> {
            if (Popups.ask(this, "Delete macro", "Delete the macro \"" + macro.name() + "\"?", "Delete", "Cancel") != 0) {
                return;
            }
            String problem = app.deleteMacro(macro.name());
            if (problem == null) {
                dispose();
            } else {
                Popups.fail(this, "Macro not deleted", problem);
            }
        });
        setLayout(new BorderLayout());
        add(form, BorderLayout.CENTER);
        add(Look.buttons(this, delete, save, Look.button("Cancel", this::dispose)), BorderLayout.SOUTH);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        Look.finish(this, owner);
        setMinimumSize(getSize());
    }
}
