package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The settings page for which modem to use, and that modem's own options. Another modem can only be picked while
 * disconnected. Changing how the modem is reached disconnects it. Everything else takes effect at the next connect.
 */
final class ModemPage extends JPanel {

    private final AppController app;
    private final SettingsDialog window;
    private final JComboBox<String> modems = new JComboBox<>();
    private final List<OptionEditor<?>> editors = new ArrayList<>();

    ModemPage(AppController app, SettingsDialog window) {
        super(new BorderLayout());
        this.app = app;
        this.window = window;
        List<ModemType> types = app.modemTypes();
        types.forEach(type -> modems.addItem(type.listedName()));
        modems.setSelectedIndex(Math.max(0, types.indexOf(app.modemType())));
        modems.setName("modem");
        Look.fix(modems, 200);
        if (app.isTncConnected() || app.isTncBusy()) {
            modems.setEnabled(false);
            modems.setToolTipText("Disconnect to pick another modem.");
        }
        showOptions(app.config().modemOptions(picked().id()));
        modems.addActionListener(e -> {
            showOptions(app.config().modemOptions(picked().id()));
            window.modemPicked();
        });
    }

    ModemType picked() {
        return app.modemTypes().get(modems.getSelectedIndex());
    }

    private void showOptions(OptionValues values) {
        removeAll();
        editors.clear();
        ModemType type = picked();
        Form form = new Form();
        form.row("Modem", null, modems);
        for (ModemOption<?> option : type.options()) {
            editors.add(editor(option, values, type));
        }
        addGroup(form, true);
        addGroup(form, false);
        if (app.modemParameters(type) != null) {
            JButton edit = new JButton("Edit modem settings…");
            edit.addActionListener(e -> editParameters());
            form.gap();
            form.row("Inside the modem", "The settings the modem keeps itself, with what its manual says about each, and "
                    + "backups of them.", edit);
        }
        add(form, BorderLayout.NORTH);
        Look.seeThrough(this);
        revalidate();
        repaint();
    }

    private static <T> OptionEditor<T> editor(ModemOption<T> option, OptionValues values, ModemType type) {
        return new OptionEditor<>(option, values.get(option), type.modemsOwn(option));
    }

    private void addGroup(Form form, boolean connection) {
        List<OptionEditor<?>> group = editors.stream().filter(editor -> editor.option.connection() == connection).toList();
        if (!group.isEmpty()) {
            form.gap();
            group.forEach(editor -> editor.addTo(form));
        }
    }

    /** It can change some of the options shown here. What was typed in the others stays. */
    private void editParameters() {
        ModemType type = picked();
        OptionValues values = app.config().modemOptions(type.id());
        OptionValues before = values.copy();
        new ModemParametersDialog(window, app, type).setVisible(true);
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

    /** The picked modem's options as they are on the page, saved or not. */
    OptionValues typed() {
        OptionValues typed = app.config().modemOptions(picked().id()).copy();
        editors.forEach(editor -> store(editor, typed));
        return typed;
    }

    /** Whether saving this page ends a connection. */
    boolean reconnects() {
        OptionValues saved = app.config().modemOptions(picked().id());
        return !picked().id().equals(app.config().getModem())
                || editors.stream().anyMatch(editor -> editor.option.connection() && isChanged(editor, saved));
    }

    void store() {
        OptionValues values = app.config().modemOptions(picked().id());
        editors.forEach(editor -> store(editor, values));
        app.config().setModem(picked().id());
    }

    private static <T> boolean isChanged(OptionEditor<T> editor, OptionValues values) {
        return !Objects.equals(editor.value(), values.get(editor.option));
    }

    private static <T> void store(OptionEditor<T> editor, OptionValues values) {
        values.set(editor.option, editor.value());
    }
}
