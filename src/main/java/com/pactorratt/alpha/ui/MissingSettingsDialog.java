package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.KnownSettings;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemOption;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Startup prompt for settings whose default could change what PactorRATT sends on the air or how it
 * talks to the TNC, when {@code settings.json} exists but lacks them or holds a value this build
 * can't read. Lists every such setting at once, each filled in with its default.
 *
 * <p>OK saves {@code settings.json} straight away, keeping the settings this build doesn't know, so
 * the next start doesn't ask again. Exit, or closing the dialog, returns false and the caller exits
 * with code 0, which the launcher reads as the user closing PactorRATT.
 */
public final class MissingSettingsDialog extends JDialog {

    private static final String[] COMMIT_LABELS = {"Line (Enter commits line)", "Message (Send commits compose)"};

    private record Row(KnownSettings.Setting setting, Supplier<Object> value) {
    }

    private final AppConfig config;
    private final ConfigStore store;
    private final ModemDrivers modems;
    private final ConfigStore.LoadResult loaded;
    private final List<Row> rows = new ArrayList<>();
    /** The options of the modem that is picked. Empty when it lacks none. */
    private final JPanel optionsForm = new JPanel(new GridBagLayout());
    private final List<Row> optionRows = new ArrayList<>();
    /** The picker, when the modem has to be asked for too. */
    private String pickedModem;
    private boolean accepted;

    private MissingSettingsDialog(AppConfig config, ConfigStore.LoadResult loaded, ConfigStore store,
                                  ModemDrivers modems) {
        super((Frame) null, "PactorRATT — Check settings", true);
        this.config = config;
        this.store = store;
        this.modems = modems;
        this.loaded = loaded;
        this.pickedModem = config.getModem();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JLabel intro = new JLabel("<html><body style='width:420px'>"
                + "Some settings in config\\settings.json are missing or couldn't be read. "
                + "They affect what PactorRATT sends on the air or how it talks to the TNC, "
                + "so check them before going on. Each is filled in with its default."
                + "</body></html>");
        intro.setBorder(BorderFactory.createEmptyBorder(12, 12, 8, 12));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));
        int y = 0;
        for (KnownSettings.Setting setting : loaded.toPrompt()) {
            if (setting.option() == null) {
                addRow(form, y++, setting);
            }
        }
        showOptions();
        GridBagConstraints below = new GridBagConstraints();
        below.gridy = y;
        below.gridwidth = 2;
        below.fill = GridBagConstraints.HORIZONTAL;
        form.add(optionsForm, below);

        JScrollPane scroll = new JScrollPane(form,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        Dimension pref = form.getPreferredSize();
        scroll.setPreferredSize(new Dimension(Math.max(pref.width + 24, 480), Math.min(pref.height + 8, 520)));

        JButton ok = new JButton("OK");
        ok.addActionListener(e -> accept());
        JButton exit = new JButton("Exit");
        exit.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(exit);
        buttons.add(ok);

        setLayout(new BorderLayout());
        add(intro, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(ok);
        pack();
        setLocationRelativeTo(null);
    }

    /**
     * Shows the prompt for what {@code loaded} lacks, applies the user's values to {@code config} and saves
     * them on OK.
     *
     * @return true on OK, false on Exit or close
     */
    public static boolean ask(AppConfig config, ConfigStore.LoadResult loaded, ConfigStore store,
                              ModemDrivers modems) {
        MissingSettingsDialog dialog = new MissingSettingsDialog(config, loaded, store, modems);
        dialog.setVisible(true);
        return dialog.accepted;
    }

    private void accept() {
        rows.addAll(optionRows);
        for (Row row : rows) {
            row.setting().apply(config, row.value().get());
        }
        try {
            store.save(config);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this,
                    "Couldn't save settings: " + e.getMessage()
                            + "\nPactorRATT will use these values now and ask again next start.",
                    "PactorRATT", JOptionPane.WARNING_MESSAGE);
        }
        accepted = true;
        dispose();
    }

    /** Asks for what the picked modem lacks, which may not be what the last one did. */
    private void showOptions() {
        optionsForm.removeAll();
        optionRows.clear();
        for (KnownSettings.Setting setting : loaded.optionsToPrompt().getOrDefault(pickedModem, List.of())) {
            OptionEditor<?> editor = editor(setting.option(), setting.value(config));
            editor.addTo(optionsForm, optionRows.size());
            optionRows.add(new Row(setting, editor::value));
        }
    }

    /** Safe, because the value is the setting's own. */
    @SuppressWarnings("unchecked")
    private static <T> OptionEditor<T> editor(ModemOption<T> option, Object value) {
        return new OptionEditor<>(option, (T) value);
    }

    private void addRow(JPanel form, int y, KnownSettings.Setting setting) {
        Object value = setting.value(config);
        GridBagConstraints label = new GridBagConstraints();
        label.gridx = 0;
        label.gridy = y;
        label.anchor = GridBagConstraints.NORTHWEST;
        label.insets = new Insets(4, 0, 4, 10);
        GridBagConstraints field = new GridBagConstraints();
        field.gridx = 1;
        field.gridy = y;
        field.weightx = 1;
        field.fill = GridBagConstraints.HORIZONTAL;
        field.anchor = GridBagConstraints.WEST;
        field.insets = new Insets(4, 0, 4, 0);

        if (setting.editor() == KnownSettings.Editor.CHECKBOX) {
            JCheckBox box = new JCheckBox(setting.label(), Boolean.TRUE.equals(value));
            field.gridx = 0;
            field.gridwidth = 2;
            form.add(box, field);
            rows.add(new Row(setting, box::isSelected));
            return;
        }

        JComponent editor;
        Supplier<Object> read;
        switch (setting.editor()) {
            case MULTILINE -> {
                JTextArea area = new JTextArea(String.valueOf(value), 3, 30);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                editor = new JScrollPane(area);
                read = area::getText;
            }
            case MODEM -> {
                JComboBox<String> combo = new JComboBox<>();
                modems.types().forEach(type -> combo.addItem(type.name()));
                combo.setSelectedIndex(Math.max(0, modems.types().indexOf(modems.type(pickedModem))));
                combo.addActionListener(e -> {
                    pickedModem = modems.types().get(combo.getSelectedIndex()).id();
                    showOptions();
                    pack();
                });
                editor = combo;
                read = () -> pickedModem;
            }
            case COMMIT_MODE -> {
                JComboBox<String> combo = new JComboBox<>(COMMIT_LABELS);
                combo.setSelectedIndex(value == CommitMode.MESSAGE ? 1 : 0);
                editor = combo;
                read = () -> combo.getSelectedIndex() == 1 ? CommitMode.MESSAGE : CommitMode.LINE;
            }
            case CQ_REPEAT -> {
                int current = value instanceof Integer i ? i : 1;
                JSpinner spinner = new JSpinner(new SpinnerNumberModel(Math.max(1, Math.min(10, current)), 1, 10, 1));
                editor = leftAligned(spinner);
                read = spinner::getValue;
            }
            default -> {
                JTextField text = new JTextField(String.valueOf(value), 20);
                editor = text;
                read = text::getText;
            }
        }
        form.add(new JLabel(setting.label()), label);
        form.add(editor, field);
        rows.add(new Row(setting, read));
    }

    /** Keeps a small field at its preferred width instead of stretching across the row. */
    private static JPanel leftAligned(JComponent component) {
        JPanel holder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        holder.add(component);
        return holder;
    }
}
