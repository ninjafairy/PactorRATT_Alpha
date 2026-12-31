package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.KnownSettings;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemOption;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Startup prompt for settings whose default could change what PactorRATT sends on the air or how it
 * talks to the modem, when {@code settings.json} exists but lacks them or holds a value this build
 * can't read. Lists every such setting at once, each filled in with its default, under the same names
 * as in the {@link SettingsDialog}.
 *
 * <p>Save writes {@code settings.json} straight away, keeping the settings this build doesn't know, so
 * the next start doesn't ask again. Exit, or closing the dialog, returns false and the caller exits
 * with code 0, which the launcher reads as the user closing PactorRATT.
 */
public final class MissingSettingsDialog extends JDialog {

    private static final int INTRO_WIDTH = 460;
    /** With this, the window still fits on a small screen. */
    private static final int MOST_HEIGHT = 520;

    private record Row(KnownSettings.Setting setting, Supplier<Object> value) {
    }

    private final AppConfig config;
    private final ConfigStore store;
    private final ModemDrivers modems;
    private final ConfigStore.LoadResult loaded;
    private final List<Row> rows = new ArrayList<>();
    /** The options of the modem that is picked. Empty when it lacks none. */
    private final Form optionsForm = new Form();
    private final List<Row> optionRows = new ArrayList<>();
    /** The page of the row above. */
    private String page = "";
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

        JPanel intro = new JPanel(new BorderLayout());
        intro.setBorder(BorderFactory.createEmptyBorder(Look.EDGE, Look.EDGE, 4, Look.EDGE));
        intro.add(Look.wrapped("Some settings in config\\settings.json are missing or couldn't be read. "
                + "They affect what PactorRATT sends on the air or how it talks to the modem, "
                + "so check them before going on. Each is filled in with its default.", INTRO_WIDTH));

        Form form = new Form();
        form.setBorder(null);
        for (KnownSettings.Setting setting : loaded.toPrompt()) {
            if (setting.option() == null) {
                addRow(form, setting);
            }
        }
        optionsForm.setBorder(null);
        showOptions();
        JPanel all = new JPanel();
        all.setLayout(new BoxLayout(all, BoxLayout.Y_AXIS));
        all.add(form);
        all.add(optionsForm);
        JScrollPane scroll = new JScrollPane(all,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = all.getPreferredSize();
                return new Dimension(size.width + 20, Math.min(size.height, MOST_HEIGHT));
            }
        };
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        setLayout(new BorderLayout());
        add(intro, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(Look.buttons(this, null, Look.button("Save", this::accept), Look.button("Exit", this::dispose)),
                BorderLayout.SOUTH);
        Look.finish(this, null);
    }

    /**
     * Shows the prompt for what {@code loaded} lacks, applies the user's values to {@code config} and saves
     * them on Save.
     *
     * @return true on Save, false on Exit or close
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
            Popups.warn(this, "Settings not saved", "Couldn't save settings: " + e.getMessage()
                    + "\nPactorRATT will use these values now and ask again next start.");
        }
        accepted = true;
        dispose();
    }

    /** Asks for what the picked modem lacks, which may not be what the last one did. */
    private void showOptions() {
        optionsForm.removeAll();
        optionRows.clear();
        List<KnownSettings.Setting> asked = loaded.optionsToPrompt().getOrDefault(pickedModem, List.of());
        String title = SettingsDialog.Page.MODEM.title();
        // Below the modem itself, there already is this heading.
        if (!asked.isEmpty() && !page.equals(title)) {
            optionsForm.heading(title);
        }
        for (KnownSettings.Setting setting : asked) {
            OptionEditor<?> editor = editor(setting.option(), setting.value(config));
            editor.addTo(optionsForm);
            optionRows.add(new Row(setting, editor::value));
        }
    }

    /** Safe, because the value is the setting's own. */
    @SuppressWarnings("unchecked")
    private static <T> OptionEditor<T> editor(ModemOption<T> option, Object value) {
        return new OptionEditor<>(option, (T) value);
    }

    private void addRow(Form form, KnownSettings.Setting setting) {
        Object value = setting.value(config);
        String label = setting.name().label();
        String beside = setting.name().beside();
        if (!setting.name().page().equals(page)) {
            page = setting.name().page();
            form.heading(page);
        }
        Supplier<Object> read;
        switch (setting.editor()) {
            case CHECKBOX -> {
                JCheckBox box = Form.check(beside, Boolean.TRUE.equals(value));
                form.row(label, null, box);
                read = box::isSelected;
            }
            case MULTILINE -> {
                JTextArea area = Form.area(String.valueOf(value), 2);
                form.lines(label, null, area);
                read = area::getText;
            }
            case MODEM -> {
                JComboBox<String> combo = new JComboBox<>();
                modems.types().forEach(type -> combo.addItem(type.listedName()));
                combo.setSelectedIndex(Math.max(0, modems.types().indexOf(modems.type(pickedModem))));
                combo.addActionListener(e -> {
                    pickedModem = modems.types().get(combo.getSelectedIndex()).id();
                    showOptions();
                    pack();
                });
                form.row(label, null, combo, new JLabel(beside));
                read = () -> pickedModem;
            }
            case COMMIT_MODE -> {
                JRadioButton[] enter = SettingsDialog.enterKey((CommitMode) value);
                form.row(label, null, enter[0]);
                form.row(label, null, enter[1]);
                read = () -> SettingsDialog.enterKey(enter);
            }
            case CQ_REPEAT -> {
                JSpinner times = Form.number(value instanceof Integer i ? Math.clamp(i, 1, AppConfig.MAX_CQ_REPEAT) : 1,
                        1, AppConfig.MAX_CQ_REPEAT);
                form.row(label, null, times, new JLabel(beside));
                read = times::getValue;
            }
            default -> {
                JTextField text = new JTextField(String.valueOf(value), 20);
                form.wide(label, null, text);
                read = text::getText;
            }
        }
        rows.add(new Row(setting, read));
    }
}
