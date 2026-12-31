package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.modem.ModemDrivers;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;

/**
 * Asks for the user's callsigns at startup while there is no Pactor Callsign, as on a new installation. PactorRATT doesn't
 * start without one.
 *
 * <p>Save writes {@code settings.json} straight away. Exit, or closing the window, returns false and the caller exits with code
 * 0, which the launcher reads as the user closing PactorRATT.
 */
public final class CallsignDialog extends JDialog {

    private final AppConfig config;
    private final ConfigStore store;
    private final CallsignFields fields;
    private boolean accepted;

    private CallsignDialog(AppConfig config, ConfigStore store, ModemDrivers modems) {
        super((Frame) null, "PactorRATT — Your callsign", true);
        this.config = config;
        this.store = store;
        fields = new CallsignFields(config, modems.usersOrAll(config.getModem(), config.modemOptions(config.getModem())));
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JLabel intro = new JLabel("<html><body style='width:380px'>PactorRATT needs your callsign to start. "
                + "You can change it later under Settings → Program.</body></html>");
        intro.setBorder(BorderFactory.createEmptyBorder(12, 12, 8, 12));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(0, 12, 8, 12));
        addRow(form, 0, CallsignFields.CALLSIGN, fields.callsign,
                "For what isn't Pactor, such as packet. Some modems have a callsign for that. "
                        + "An SSID can be in it, such as N0CALL-7.");
        addRow(form, 1, CallsignFields.PACTOR_CALLSIGN, fields.pactor,
                "What other stations see. It is filled in from the one above. "
                        + "Change it if you use another one on the air, such as N0CALL/P.");

        setLayout(new BorderLayout());
        add(intro, BorderLayout.NORTH);
        add(form, BorderLayout.CENTER);
        add(Look.buttons(this, null, Look.button("Save", this::accept), Look.button("Exit", this::dispose)), BorderLayout.SOUTH);
        setResizable(false);
        Look.finish(this, null);
    }

    /**
     * Sets both callsigns in {@code config} and saves them on Save.
     *
     * @return true on Save, false on Exit or close
     */
    public static boolean ask(AppConfig config, ConfigStore store, ModemDrivers modems) {
        CallsignDialog dialog = new CallsignDialog(config, store, modems);
        dialog.setVisible(true);
        return dialog.accepted;
    }

    private void accept() {
        JTextField wrong = fields.wrong();
        if (wrong != null) {
            Popups.warn(this, "Callsign", fields.problem());
            wrong.requestFocusInWindow();
            wrong.selectAll();
            return;
        }
        fields.save(config);
        try {
            store.save(config);
        } catch (IOException e) {
            Popups.warn(this, "Settings not saved", "Couldn't save settings: " + e.getMessage()
                    + "\nPactorRATT will use your callsign now and ask again next start.");
        }
        accepted = true;
        dispose();
    }

    private static void addRow(JPanel form, int row, String name, JTextField field, String about) {
        GridBagConstraints at = new GridBagConstraints();
        at.gridx = 0;
        at.gridy = row * 2;
        at.anchor = GridBagConstraints.WEST;
        at.insets = new Insets(6, 0, 0, 10);
        JLabel label = new JLabel(name);
        label.setLabelFor(field);
        form.add(label, at);
        at.gridx = 1;
        at.weightx = 1;
        at.insets = new Insets(6, 0, 0, 0);
        form.add(field, at);
        at.gridy++;
        at.insets = new Insets(2, 0, 4, 0);
        form.add(new JLabel("<html><body style='width:270px'>" + about + "</body></html>"), at);
    }
}
