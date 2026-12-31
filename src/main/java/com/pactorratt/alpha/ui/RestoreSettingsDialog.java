package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.SettingsBackup;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.SettingsVisit.Difference;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Puts a backup of the modem's own settings back on it, for good, such as after a reset. It goes to the modem, shows
 * only what differs, and changes what is ticked.
 */
final class RestoreSettingsDialog extends JDialog {

    private static final String[] COLUMNS = {"Restore", "Setting", "On the modem now", "In the backup"};

    private final transient AppController app;
    private final transient ModemType type;
    private final JList<SettingsBackup> backups;
    private final JButton compare = new JButton("Compare with the modem");
    private final JButton restore = new JButton("Restore");
    private final JLabel status = new JLabel(" ");
    private final List<Difference> differences = new ArrayList<>();
    private final List<Boolean> ticked = new ArrayList<>();
    private final Rows model = new Rows();
    /** Open from the first comparison until this window closes. Only used by one worker at a time. */
    private transient volatile SettingsVisit visit;
    private boolean working;
    private boolean closing;

    RestoreSettingsDialog(Window owner, AppController app, ModemType type, ModemParameters parameters) {
        super(owner, type.name() + " — Restore a backup", ModalityType.APPLICATION_MODAL);
        this.app = app;
        this.type = type;
        List<SettingsBackup> found = List.of();
        try {
            found = parameters.backups();
        } catch (IOException e) {
            status.setText("The backups can't be read: " + e.getMessage());
        }
        backups = new JList<>(found.toArray(SettingsBackup[]::new));
        backups.setName("backups");
        backups.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        backups.setSelectedIndex(0);
        backups.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focused) {
                SettingsBackup backup = (SettingsBackup) value;
                return super.getListCellRendererComponent(list, index + 1 + ".  " + backup.made() + "   " + backup.modem()
                        + (index == 0 ? "   (newest)" : ""), index, selected, focused);
            }
        });
        backups.addListSelectionListener(e -> showNothing());
        backups.setVisibleRowCount(5);

        JTable table = new JTable(model);
        table.setName("differences");
        table.getTableHeader().setReorderingAllowed(false);
        table.setGridColor(UiColors.GRID);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(0).setMaxWidth(70);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(700, 260));

        compare.addActionListener(e -> compare());
        restore.addActionListener(e -> restore());
        status.setName("status");

        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(new JLabel("Pick a backup. This changes the modem's own settings for good. What it has now is backed up "
                + "first."), BorderLayout.NORTH);
        top.add(new JScrollPane(backups), BorderLayout.CENTER);
        JPanel middle = new JPanel(new BorderLayout(0, 6));
        middle.add(scroll, BorderLayout.CENTER);
        middle.add(status, BorderLayout.SOUTH);
        JPanel all = new JPanel(new BorderLayout(0, 8));
        all.setBorder(new EmptyBorder(10, Look.EDGE, 0, Look.EDGE));
        all.add(top, BorderLayout.NORTH);
        all.add(middle, BorderLayout.CENTER);
        setLayout(new BorderLayout());
        add(all, BorderLayout.CENTER);
        add(Look.buttons(this, compare, restore, Look.button("Close", this::close)), BorderLayout.SOUTH);
        // Restore changes the modem for good, so Enter doesn't press it.
        getRootPane().setDefaultButton(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                close();
            }
        });
        if (found.isEmpty()) {
            status.setText("There is no backup yet. One is made at every connect.");
        }
        buttons();
        Look.finish(this, owner);
    }

    private void showNothing() {
        differences.clear();
        ticked.clear();
        model.fireTableDataChanged();
        buttons();
    }

    private void buttons() {
        backups.setEnabled(!working);
        compare.setEnabled(!working && backups.getSelectedValue() != null);
        restore.setEnabled(!working && ticked.contains(true));
    }

    /** Something at the modem, off the event thread. */
    private interface Work {
        /** @return what to do then, on the event thread */
        Runnable run() throws IOException, InterruptedException;
    }

    /** @param failed the title of the message when it didn't work */
    private void work(String doing, String failed, Work work) {
        working = true;
        status.setText(doing);
        buttons();
        Thread worker = new Thread(() -> {
            Runnable then;
            try {
                then = work.run();
            } catch (IOException e) {
                leave();
                then = () -> {
                    status.setText(" ");
                    Popups.warn(this, failed, e.getMessage());
                };
            } catch (InterruptedException e) {
                then = () -> status.setText("Stopped.");
            }
            Runnable done = then;
            SwingUtilities.invokeLater(() -> {
                working = false;
                if (closing) {
                    close();
                    return;
                }
                done.run();
                buttons();
            });
        }, "modem-settings");
        worker.setDaemon(true);
        worker.start();
    }

    private void compare() {
        SettingsBackup backup = backups.getSelectedValue();
        showNothing();
        work("Reading the modem's settings…", "Settings not read", () -> {
            if (visit == null) {
                visit = app.visitModemSettings(type);
            }
            if (visit == null) {
                return () -> status.setText("Stopped.");
            }
            List<Difference> found = visit.differences(backup);
            String modem = visit.modem();
            return () -> {
                differences.addAll(found);
                found.forEach(difference -> ticked.add(true));
                model.fireTableDataChanged();
                status.setText(found.isEmpty() ? "This " + modem + " has all of it already."
                        : found.size() + (found.size() == 1 ? " setting differs" : " settings differ") + " on this " + modem
                        + ". Untick what should stay.");
            };
        });
    }

    private void restore() {
        List<Difference> chosen = new ArrayList<>();
        for (int i = 0; i < differences.size(); i++) {
            if (ticked.get(i)) {
                chosen.add(differences.get(i));
            }
        }
        work("Changing the modem's settings…", "Backup not restored", () -> {
            List<Difference> failed = visit.restore(chosen);
            return () -> {
                showNothing();
                int done = chosen.size() - failed.size();
                status.setText("Restored " + done + (done == 1 ? " setting." : " settings.") + (failed.isEmpty() ? ""
                        : " The modem didn't take: " + failed.stream().map(Difference::key).collect(Collectors.joining(", "))));
            };
        });
    }

    /** Blocks. */
    private void leave() {
        SettingsVisit open = visit;
        visit = null;
        if (open != null) {
            open.close();
        }
    }

    private void close() {
        if (working) {
            closing = true;
            status.setText("Closing…");
            return;
        }
        Thread closer = new Thread(this::leave, "modem-settings");
        closer.setDaemon(true);
        closer.start();
        dispose();
    }

    private final class Rows extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return differences.size();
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
        public Class<?> getColumnClass(int column) {
            return column == 0 ? Boolean.class : Object.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0 && !working;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Difference difference = differences.get(row);
            return switch (column) {
                case 0 -> ticked.get(row);
                case 1 -> difference.key() + (difference.name().isEmpty() ? "" : " – " + difference.name());
                case 2 -> difference.now();
                default -> difference.backup();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            ticked.set(row, Boolean.TRUE.equals(value));
            buttons();
        }
    }
}
