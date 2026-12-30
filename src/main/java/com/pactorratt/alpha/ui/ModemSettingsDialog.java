package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Which modem to use, and that modem's own options. Another modem can only be picked while disconnected.
 * Changing how the modem is reached disconnects it. Everything else takes effect at the next connect. Another modem may not
 * take the user's callsigns, and then the user is told when it is saved.
 */
public final class ModemSettingsDialog extends JDialog {

    private final AppController app;
    private final JComboBox<String> modems = new JComboBox<>();
    private final JPanel form = new JPanel();
    private final List<OptionEditor<?>> editors = new ArrayList<>();

    public ModemSettingsDialog(Window owner, AppController app) {
        super(owner, "Settings — Modem", ModalityType.APPLICATION_MODAL);
        this.app = app;
        List<ModemType> types = app.modemTypes();
        types.forEach(type -> modems.addItem(type.listedName()));
        modems.setSelectedIndex(Math.max(0, types.indexOf(app.modemType())));
        modems.setName("modem");
        // The width it asks for cuts the names off.
        Dimension size = modems.getPreferredSize();
        modems.setPreferredSize(new Dimension(size.width * 2, size.height));
        if (app.isTncConnected() || app.isTncBusy()) {
            modems.setEnabled(false);
            modems.setToolTipText("Disconnect to pick another modem.");
        }
        modems.addActionListener(e -> showOptions());

        JPanel picker = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        picker.setBorder(new EmptyBorder(10, 10, 0, 10));
        picker.add(new JLabel("Modem"));
        picker.add(modems);

        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(new EmptyBorder(6, 10, 6, 10));

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton save = new JButton("Save");
        save.addActionListener(e -> save());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(save);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        add(picker, BorderLayout.NORTH);
        add(form, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        showOptions();
        setLocationRelativeTo(owner);
    }

    private ModemType picked() {
        return app.modemTypes().get(modems.getSelectedIndex());
    }

    private void showOptions() {
        showOptions(app.config().modemOptions(picked().id()));
    }

    private void showOptions(OptionValues values) {
        form.removeAll();
        editors.clear();
        for (ModemOption<?> option : picked().options()) {
            editors.add(editor(option, values, picked()));
        }
        addGroup("Connection", true);
        addGroup("Options", false);
        if (app.modemParameters(picked()) != null) {
            JButton edit = new JButton("Edit modem settings…");
            edit.setToolTipText("The settings the modem keeps itself, with what its manual says about each, and backups "
                    + "of them.");
            edit.addActionListener(e -> editParameters());
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            row.add(edit);
            form.add(row);
        }
        pack();
    }

    /** It can change some of the options shown here. What was typed in the others stays. */
    private void editParameters() {
        ModemType type = picked();
        OptionValues values = app.config().modemOptions(type.id());
        OptionValues before = values.copy();
        new ModemParametersDialog(this, app, type).setVisible(true);
        OptionValues shown = values.copy();
        for (OptionEditor<?> editor : editors) {
            keepTyped(editor, before, shown);
        }
        showOptions(shown);
    }

    private static <T> void keepTyped(OptionEditor<T> editor, OptionValues before, OptionValues shown) {
        if (Objects.equals(before.get(editor.option), shown.get(editor.option))) {
            shown.set(editor.option, editor.value());
        }
    }

    private static <T> OptionEditor<T> editor(ModemOption<T> option, OptionValues values, ModemType type) {
        return new OptionEditor<>(option, values.get(option), type.modemsOwn(option));
    }

    private void addGroup(String title, boolean connection) {
        JPanel group = new JPanel(new GridBagLayout());
        group.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(title), new EmptyBorder(2, 6, 4, 6)));
        int row = 0;
        for (OptionEditor<?> editor : editors) {
            if (editor.option.connection() == connection) {
                editor.addTo(group, row++);
            }
        }
        if (row > 0) {
            form.add(group);
        }
    }

    private void save() {
        AppConfig config = app.config();
        String before = config.getModem();
        ModemType type = picked();
        OptionValues values = config.modemOptions(type.id());
        boolean reconnects = !type.id().equals(before)
                || editors.stream().anyMatch(editor -> editor.option.connection() && isChanged(editor, values));
        if (reconnects && !app.mayEndLink(this, "This change disconnects the TNC, which")) {
            return;
        }
        editors.forEach(editor -> store(editor, values));
        config.setModem(type.id());
        dispose();
        app.modemSettingsChanged(before, reconnects);
        app.checkCallsigns(getOwner());
    }

    private static <T> boolean isChanged(OptionEditor<T> editor, OptionValues values) {
        return !Objects.equals(editor.value(), values.get(editor.option));
    }

    private static <T> void store(OptionEditor<T> editor, OptionValues values) {
        values.set(editor.option, editor.value());
    }
}
