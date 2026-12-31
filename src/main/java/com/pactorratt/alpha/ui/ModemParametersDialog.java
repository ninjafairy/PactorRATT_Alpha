package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
import com.pactorratt.alpha.modem.ModemParameter.Choice;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemType;

import javax.swing.AbstractAction;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.CellRendererPane;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The settings the modem keeps itself: what it has, and what PactorRATT uses instead while it is connected. A click
 * shows one, and changes it if that is allowed. Those that can't be changed here are grey and have a lock, and nothing
 * else is grey. The risky ones are like that until the user unlocks them, which only lasts as long as this window.
 */
final class ModemParametersDialog extends JDialog {

    /** What to do with the selected row. A test finds it by this name. */
    static final String OPEN = "open";
    private static final String[] COLUMNS = {"Setting", "Modem's name", "On the modem", "For PactorRATT", "Factory"};
    /** The fourth has room for the longest default of all modems, with what is said about it. */
    private static final int[] WIDTHS = {200, 92, 135, 325, 153};
    private static final int MODEMS_COLUMN = 2;
    private static final int PROGRAMS_COLUMN = 3;
    private static final int FACTORY_COLUMN = 4;

    private final AppController app;
    private final ModemType type;
    private final ModemParameters parameters;
    /** What fits the text in the Find box: a {@link ModemParameter}, or the name of a group above its first. */
    private final List<Object> rows = new ArrayList<>();
    private final Rows model = new Rows();
    private final JTable table = new JTable(model) {
        /** The name of a group goes over all columns. */
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            for (int row = 0; row < rows.size(); row++) {
                Rectangle line = getCellRect(row, 0, false);
                line.width = getWidth() - line.x;
                if (!(rows.get(row) instanceof ModemParameter) && g.hitClip(line.x, line.y, line.width, line.height)) {
                    Component name = prepareRenderer(getCellRenderer(row, 0), row, 0);
                    SwingUtilities.paintComponent(g, name, painter, line);
                }
            }
        }
    };
    private final CellRendererPane painter = new CellRendererPane();
    private final JLabel status = new JLabel(" ");
    private final JCheckBox unlock = Form.check("Unlock risky settings", false);
    private final JTextField find = new JTextField(14);

    ModemParametersDialog(Window owner, AppController app, ModemType type) {
        super(owner, type.name() + " — Settings", ModalityType.APPLICATION_MODAL);
        this.app = app;
        this.type = type;
        parameters = app.modemParameters(type);
        fill();

        table.setName("parameters");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultRenderer(Object.class, new Cell());
        table.getTableHeader().setReorderingAllowed(false);
        boolean modemShowsThem = parameters.modemShowsThem();
        table.setRowHeight(table.getRowHeight() + 4);
        table.setGridColor(UiColors.GRID);
        table.setFillsViewportHeight(true);
        for (int i = 0; i < WIDTHS.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(WIDTHS[i]);
        }
        if (!modemShowsThem) {
            table.getColumnModel().getColumn(FACTORY_COLUMN).setHeaderValue("Standard");
            table.removeColumn(table.getColumnModel().getColumn(MODEMS_COLUMN));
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
        scroll.setPreferredSize(new Dimension(930, 500));

        boolean someAreRisky = parameters.all().stream().anyMatch(parameter -> parameter.access() == Access.RISKY);
        JLabel help = new JLabel("<html>Click a setting to change it. " + (modemShowsThem
                ? "PactorRATT uses your value while it is connected, and the modem gets its own back afterwards."
                : "PactorRATT sets your values at each connect. This modem can't show what it has.")
                + "<br>Grey ones with a lock can't be changed. Click one to see why."
                + (someAreRisky ? " <b>Unlock risky settings</b> opens some of them." : "") + "</html>");
        help.setName("help");
        status.setName("status");

        JButton restore = new JButton("Restore a backup…");
        restore.addActionListener(e -> {
            new RestoreSettingsDialog(this, app, type, parameters).setVisible(true);
            model.fireTableDataChanged();
        });
        if (app.isTncConnected() || app.isTncBusy()) {
            restore.setEnabled(false);
            restore.setToolTipText("Disconnect first.");
        }
        unlock.setName("unlock");
        unlock.setToolTipText("PactorRATT works without the usual value of these, but something unexpected can happen.");
        unlock.addActionListener(e -> unlock());
        find.setName("find");
        find.setToolTipText("Part of a name, in either of the first two columns");
        find.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                fill();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                fill();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // Only for styles.
            }
        });
        // Enter goes on to what was found instead of closing the window.
        find.addActionListener(e -> selectFirst());
        JLabel findLabel = new JLabel("Find");
        findLabel.setLabelFor(find);
        JPanel search = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        search.add(findLabel);
        search.add(find);

        JPanel top = new JPanel(new BorderLayout(20, 0));
        top.setBorder(new EmptyBorder(10, Look.EDGE, 8, Look.EDGE - 6));
        top.add(help, BorderLayout.CENTER);
        top.add(search, BorderLayout.EAST);
        status.setBorder(new EmptyBorder(6, 0, 0, 0));
        JPanel middle = new JPanel(new BorderLayout());
        middle.setBorder(new EmptyBorder(0, Look.EDGE, 0, Look.EDGE));
        middle.add(scroll, BorderLayout.CENTER);
        middle.add(status, BorderLayout.SOUTH);
        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
        if (someAreRisky) {
            left.add(unlock);
            left.add(Box.createHorizontalStrut(12));
        }
        if (modemShowsThem) {
            left.add(restore);
        }

        setLayout(new BorderLayout());
        add(top, BorderLayout.NORTH);
        add(middle, BorderLayout.CENTER);
        add(Look.buttons(this, left, Look.button("Close", this::dispose)), BorderLayout.SOUTH);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        if (modemShowsThem && parameters.all().stream().allMatch(parameter -> parameters.modems(parameter) == null)) {
            status.setText("Connect once to see what your modem has.");
        }
        Look.finish(this, owner);
        table.requestFocusInWindow();
    }

    private void fill() {
        String wanted = find.getText().strip().toLowerCase(Locale.ROOT);
        rows.clear();
        String group = "";
        for (ModemParameter parameter : parameters.all()) {
            if (!(parameter.name() + "\n" + parameter.key()).toLowerCase(Locale.ROOT).contains(wanted)) {
                continue;
            }
            if (!parameter.group().equals(group)) {
                group = parameter.group();
                rows.add(group);
            }
            rows.add(parameter);
        }
        model.fireTableDataChanged();
    }

    private void selectFirst() {
        if (!rows.isEmpty()) {
            // Above it is the name of its group.
            table.setRowSelectionInterval(1, 1);
            table.requestFocusInWindow();
        }
    }

    /** A value with what it means. @param unknown for null */
    static String shown(ModemParameter parameter, String value, String unknown) {
        if (value == null) {
            return unknown;
        }
        return parameter.choices().stream().filter(choice -> choice.value().equals(value)).map(Choice::toString)
                .findFirst().orElse(value);
    }

    /** What the modem has while PactorRATT is connected, as far as that can be said. */
    private String used(ModemParameter parameter) {
        String chosen = parameters.chosen(parameter);
        if (chosen != null) {
            return shown(parameter, chosen, "");
        }
        String usual = parameters.usual(parameter);
        if (usual != null) {
            return shown(parameter, usual, "")
                    + (parameter.changeable() ? " (PactorRATT's default)" : " (set by PactorRATT)");
        }
        return parameter.access() == Access.ELSEWHERE ? "set in another window"
                : parameters.modemShowsThem() ? "the modem's own" : "the standard";
    }

    /** Whether it can't be changed at the moment. */
    private boolean isLocked(ModemParameter parameter) {
        return !parameter.changeable() || parameter.access() == Access.RISKY && !unlock.isSelected();
    }

    /** The box was clicked. */
    private void unlock() {
        if (unlock.isSelected() && !agreesToRisk()) {
            unlock.setSelected(false);
            return;
        }
        status.setText(unlock.isSelected() ? "The risky settings can be changed until you close this window."
                : "The risky settings are locked again. What you changed stays in use.");
        table.repaint();
    }

    private boolean agreesToRisk() {
        return Popups.ask(this, "These settings can cause trouble", "With another value, PactorRATT or your modem may do things you "
                + "don't expect. Each setting says what can go wrong.\n\nWhat you change stays in use at every connect until you "
                + "change it back.", "Unlock", "Cancel") == 0;
    }

    private void open() {
        int row = table.getSelectedRow();
        if (row < 0 || !(rows.get(row) instanceof ModemParameter parameter)) {
            return;
        }
        new ModemParameterDialog(this, parameters, parameter, isLocked(parameter), value -> choose(parameter, value))
                .setVisible(true);
    }

    private void choose(ModemParameter parameter, String value) {
        try {
            parameters.choose(parameter, value);
        } catch (IOException e) {
            Popups.fail(this, parameter.key() + " not saved", "The new value couldn't be saved:\n" + e.getMessage());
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
                case PROGRAMS_COLUMN -> used(parameter);
                default -> shown(parameter, parameter.factory(), "");
            };
        }
    }

    /** Groups stand out, and so does what the user has chosen. What can't be changed is grey. */
    private final class Cell extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            int shown = table.convertColumnIndexToModel(column);
            super.getTableCellRendererComponent(table, value, selected, false, row, column);
            Color quiet = UIManager.getColor("Label.disabledForeground");
            quiet = quiet == null ? Color.GRAY : quiet;
            ModemParameter parameter = rows.get(row) instanceof ModemParameter one ? one : null;
            boolean locked = parameter != null && isLocked(parameter);
            boolean chosen = parameter != null && shown == PROGRAMS_COLUMN && parameters.chosen(parameter) != null;
            setFont(table.getFont().deriveFont(parameter == null || chosen ? Font.BOLD : Font.PLAIN));
            setIcon(parameter == null || shown != 0 ? null : new Lock(locked ? selected ? getForeground() : quiet : null));
            if (!selected) {
                setBackground(parameter == null ? UIManager.getColor("Panel.background") : table.getBackground());
                setForeground(chosen && parameter.access() == Access.RISKY ? UiColors.RISK
                        : locked ? quiet : table.getForeground());
            }
            setToolTipText(value == null || value.toString().isEmpty() ? null : value.toString());
            return this;
        }
    }

    /** A small lock in front of a name, or room for one, so that all names begin at the same place. */
    private record Lock(Color color) implements Icon {

        private static final int WIDTH = 14;
        private static final int HEIGHT = 12;

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            if (color == null) {
                return;
            }
            Graphics2D pen = (Graphics2D) g.create();
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.translate(x, y);
            pen.setColor(color);
            pen.fill(new Rectangle2D.Double(1, 5, 9, 7));
            pen.draw(new Arc2D.Double(3, 1, 5, 7, 0, 180, Arc2D.OPEN));
            pen.dispose();
        }

        @Override
        public int getIconWidth() {
            return WIDTH;
        }

        @Override
        public int getIconHeight() {
            return HEIGHT;
        }
    }
}
