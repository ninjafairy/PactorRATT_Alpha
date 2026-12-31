package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Window;

/** The one place to edit the CQ, from the settings and with a right-click on the CQ button. Save writes it at once. */
final class CqDialog extends JDialog {

    /** Blocks until it is closed. */
    static void open(Window owner, AppController app) {
        new CqDialog(owner, app).setVisible(true);
    }

    private CqDialog(Window owner, AppController app) {
        super(owner, "CQ", ModalityType.APPLICATION_MODAL);
        AppConfig config = app.config();
        JTextArea text = Form.area(config.getCannedCqText(), 3);
        JTextArea footer = Form.area(config.getCannedCqFooter(), 2);
        JSpinner repeat = Form.number(config.getCqRepeat(), 1, AppConfig.MAX_CQ_REPEAT);
        FecPicker how = new FecPicker(own -> {
        });
        how.offer(app.fec(), app.customCqFec());
        how.pick(app.cqFecPicked());
        JTextArea preview = Form.area("", 6);
        preview.setEditable(false);
        preview.setBackground(UIManager.getColor("TextField.inactiveBackground"));
        Runnable show = () -> {
            preview.setText(AppConfig.cqPayload(text.getText(), footer.getText(), (Integer) repeat.getValue()));
            preview.setCaretPosition(0);
        };
        onChange(text, show);
        onChange(footer, show);
        repeat.addChangeListener(e -> show.run());
        show.run();

        Form form = new Form(80);
        form.lines("CQ text", "Sent as often as Repeat says. If it is empty, only the footer goes out.", text);
        form.row("Repeat", "How many copies of the CQ text to send. 1 to 10.", repeat, new JLabel("times"));
        form.lines("Footer", "Sent once, after the repeated CQ text.", footer);
        // With one way to send FEC there is nothing to pick.
        form.row("Send as", "The FEC mode of the CQ. It doesn't change the one picked in the FEC window.", how)
                .setVisible(how.isVisible());
        form.gap();
        form.lines("Preview", "What goes out.", preview);

        setLayout(new BorderLayout());
        add(form, BorderLayout.CENTER);
        add(Look.buttons(this, null, Look.button("Save", () -> {
            app.saveCqSettings(text.getText(), footer.getText(), (Integer) repeat.getValue(), how.picked(), how.own());
            dispose();
        }), Look.button("Cancel", this::dispose)), BorderLayout.SOUTH);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        Look.finish(this, owner);
    }

    private static void onChange(JTextArea area, Runnable then) {
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                then.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                then.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // Only for styles.
            }
        });
    }
}
