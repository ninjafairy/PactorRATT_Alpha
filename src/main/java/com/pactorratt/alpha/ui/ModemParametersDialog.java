package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Choice;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemType;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The settings the modem keeps itself: what it has, and what PactorRATT uses instead while it is connected. A click
 * changes one. Those the program sets itself are grey.
 */
final class ModemParametersDialog extends JDialog {

    /** What to do with the selected row. A test finds it by this name. */
    static final String OPEN = "open";
    private static final String[] COLUMNS = {"Setting", "Modem's name", "On the modem", "For PactorRATT", "Factory"};
    private static final int[] WIDTHS = {210, 95, 170, 170, 170};

    private final AppController app;
    private final ModemType type;
    private final ModemParameters parameters;
    /** A {@link ModemParameter}, or the name of a group above its first. */
    private final List<Object> rows = new ArrayList<>();
    private final Rows model = new Rows();
    private final JTable table = new JTable(model);
    private final JLabel status = new JLabel(" ");

    ModemParametersDialog(Window owner, AppController app, ModemType type) {
        super(owner, type.name() + " — Settings", ModalityType.APPLICATION_MODAL);
        this.app = app;
        this.type = type;
        parameters = app.modemParameters(type);
        String group = "";
        for (ModemParameter parameter : parameters.all()) {
            if (!parameter.group().equals(group)) {
                group = parameter.group();
                rows.add(group);
            }
            rows.add(parameter);
        }

        table.setName("parameters");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultRenderer(Object.class, new Cell());
        table.getTableHeader().setReorderingAllowed(false);
        table.setRowHeight(table.getRowHeight() + 4);
        for (int i = 0; i < WIDTHS.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(WIDTHS[i]);
        }
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (table.rowAtPoint(e.getPoint()) >= 0) {
                    open();
                }
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ENTER"), OPEN);
        table.getActionMap().put(OPEN, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                open();
            }
        });
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(840, 520));

        JLabel help = new JLabel("Click a setting to change it. PactorRATT uses your value while it is connected, and the "
                + "modem gets its own back afterwards.");
        help.setBorder(new EmptyBorder(0, 0, 8, 0));
        status.setName("status");

        JButton restore = new JButton("Restore a backup…");
        restore.addActionListener(e -> {
            new RestoreSettingsDialog(this, app, type, parameters).setVisible(true);
            model.fireTableDataChanged();
        });
        if (app.isTncConnected() || app.isTncBusy()) {
            restore.setEnabled(false);
            restore.setToolTipText("Disconnect first. The modem only shows its settings before it is connected.");
        }
        JButton close = new JButton("Close");
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(restore);
        buttons.add(close);
        JPanel below = new JPanel(new BorderLayout());
        below.setBorder(new EmptyBorder(8, 0, 0, 0));
        below.add(status, BorderLayout.CENTER);
        below.add(buttons, BorderLayout.EAST);

        JPanel all = new JPanel(new BorderLayout());
        all.setBorder(new EmptyBorder(10, 12, 10, 12));
        all.add(help, BorderLayout.NORTH);
        all.add(scroll, BorderLayout.CENTER);
        all.add(below, BorderLayout.SOUTH);
        setContentPane(all);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        if (parameters.all().stream().allMatch(parameter -> parameters.modems(parameter) == null)) {
            status.setText("Connect once to see what your modem has.");
        }
        pack();
        setLocationRelativeTo(owner);
    }

    /** A value with what it means. @param unknown for null */
    static String shown(ModemParameter parameter, String value, String unknown) {
        if (value == null) {
            return unknown;
        }
        return parameter.choices().stream().filter(choice -> choice.value().equals(value)).map(Choice::toString)
                .findFirst().orElse(value);
    }

    private void open() {
        int row = table.getSelectedRow();
        if (row < 0 || !(rows.get(row) instanceof ModemParameter parameter)) {
            return;
        }
        if (parameter.fixed() != null) {
            JOptionPane.showMessageDialog(this, parameter.fixed(), parameter.key() + " – " + parameter.name(),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new ModemParameterDialog(this, parameters, parameter, value -> choose(parameter, value)).setVisible(true);
    }

    private void choose(ModemParameter parameter, String value) {
        try {
            parameters.choose(parameter, value);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Not saved: " + e.getMessage(), parameter.key(), JOptionPane.ERROR_MESSAGE);
            return;
        }
        status.setText(parameter.key() + " saved.");
        app.modemParameterChosen(type, parameter, value, told -> status.setText(parameter.key() + " saved. " + told));
        model.fireTableDataChanged();
    }

    private final class Rows extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            if (!(rows.get(row) instanceof ModemParameter parameter)) {
                return column == 0 ? rows.get(row) : "";
            }
            return switch (column) {
                case 0 -> parameter.name();
                case 1 -> parameter.key();
                case 2 -> shown(parameter, parameters.modems(parameter), "");
                case 3 -> parameter.fixed() != null ? "set by PactorRATT"
                        : shown(parameter, parameters.chosen(parameter), "the modem's own");
                default -> shown(parameter, parameter.factory(), "");
            };
        }
    }

    /** Groups stand out, and what can't be changed, or isn't, is quieter. */
    private final class Cell extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, false, row, column);
            Color quiet = UIManager.getColor("Label.disabledForeground");
            quiet = quiet == null ? Color.GRAY : quiet;
            boolean group = !(rows.get(row) instanceof ModemParameter);
            setFont(table.getFont().deriveFont(group ? Font.BOLD : Font.PLAIN));
            if (!selected) {
                setBackground(group ? UIManager.getColor("Panel.background") : table.getBackground());
                boolean faint = rows.get(row) instanceof ModemParameter parameter && (parameter.fixed() != null
                        || column == 3 && parameters.chosen(parameter) == null || column == 4);
                setForeground(faint ? quiet : table.getForeground());
            }
            setToolTipText(value == null || value.toString().isEmpty() ? null : value.toString());
            return this;
        }
    }
}
