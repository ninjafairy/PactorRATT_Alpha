package com.pactorratt.alpha.ui;

import com.fazecast.jSerialComm.SerialPort;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.config.ConfigStore;
import com.pactorratt.alpha.config.KnownSettings;
import com.pactorratt.alpha.modem.ModemDrivers;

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

    private static final Integer[] BAUD_RATES = {300, 600, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200};
    private static final Integer[] DATA_BITS = {7, 8};
    private static final Integer[] STOP_BITS = {1, 2};
    private static final String[] PARITIES = {"NONE", "EVEN", "ODD"};
    private static final String[] FLOW_CONTROLS = {"NONE", "RTS_CTS", "XON_XOFF"};
    private static final String[] COMMIT_LABELS = {"Line (Enter commits line)", "Message (Send commits compose)"};

    private record Row(KnownSettings.Setting setting, Supplier<Object> value) {
    }

    private final AppConfig config;
    private final ConfigStore store;
    private final List<Row> rows = new ArrayList<>();
    private boolean accepted;

    private MissingSettingsDialog(AppConfig config, List<KnownSettings.Setting> settings, ConfigStore store) {
        super((Frame) null, "PactorRATT — Check settings", true);
        this.config = config;
        this.store = store;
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
        for (KnownSettings.Setting setting : settings) {
            addRow(form, y++, setting);
        }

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
     * Shows the prompt for {@code settings}, applies the user's values to {@code config} and saves
     * them on OK.
     *
     * @return true on OK, false on Exit or close
     */
    public static boolean ask(AppConfig config, List<KnownSettings.Setting> settings, ConfigStore store) {
        MissingSettingsDialog dialog = new MissingSettingsDialog(config, settings, store);
        dialog.setVisible(true);
        return dialog.accepted;
    }

    private void accept() {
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
            case COM_PORT -> {
                JComboBox<String> ports = new JComboBox<>();
                ports.setEditable(true);
                try {
                    SerialPort[] found = SerialPort.getCommPorts();
                    if (found != null) {
                        for (SerialPort port : found) {
                            ports.addItem(port.getSystemPortName());
                        }
                    }
                } catch (Throwable t) {
                    ports.setToolTipText("Could not list serial ports. You can still type a port name (e.g. COM3).");
                }
                ports.setSelectedItem(String.valueOf(value));
                editor = ports;
                read = () -> {
                    Object selected = ports.getEditor().getItem();
                    return selected == null ? "" : selected.toString().trim();
                };
            }
            case BAUD_RATE -> {
                JComboBox<Integer> combo = integerCombo(BAUD_RATES, (Integer) value);
                editor = combo;
                read = combo::getSelectedItem;
            }
            case DATA_BITS -> {
                JComboBox<Integer> combo = integerCombo(DATA_BITS, (Integer) value);
                editor = combo;
                read = combo::getSelectedItem;
            }
            case STOP_BITS -> {
                JComboBox<Integer> combo = integerCombo(STOP_BITS, (Integer) value);
                editor = combo;
                read = combo::getSelectedItem;
            }
            case PARITY -> {
                JComboBox<String> combo = new JComboBox<>(PARITIES);
                combo.setSelectedItem(value);
                editor = combo;
                read = combo::getSelectedItem;
            }
            case FLOW_CONTROL -> {
                JComboBox<String> combo = new JComboBox<>(FLOW_CONTROLS);
                combo.setSelectedItem(value);
                editor = combo;
                read = combo::getSelectedItem;
            }
            case MODEM -> {
                List<String> ids = List.copyOf(ModemDrivers.names().keySet());
                JComboBox<String> combo = new JComboBox<>(ModemDrivers.names().values().toArray(new String[0]));
                combo.setSelectedIndex(Math.max(0, ids.indexOf(value)));
                editor = combo;
                read = () -> ids.get(combo.getSelectedIndex());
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
            case NUMBER -> {
                int fallback = value instanceof Integer i ? i : 0;
                JTextField text = new JTextField(Integer.toString(fallback), 5);
                editor = leftAligned(text);
                read = () -> {
                    try {
                        return Integer.parseInt(text.getText().trim());
                    } catch (NumberFormatException e) {
                        return fallback;
                    }
                };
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

    private static JComboBox<Integer> integerCombo(Integer[] choices, Integer value) {
        JComboBox<Integer> combo = new JComboBox<>(choices);
        boolean listed = false;
        for (Integer choice : choices) {
            if (choice.equals(value)) {
                listed = true;
                break;
            }
        }
        if (!listed && value != null) {
            combo.addItem(value);
        }
        combo.setSelectedItem(value);
        return combo;
    }

    /** Keeps a small field at its preferred width instead of stretching across the row. */
    private static JPanel leftAligned(JComponent component) {
        JPanel holder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        holder.add(component);
        return holder;
    }
}
