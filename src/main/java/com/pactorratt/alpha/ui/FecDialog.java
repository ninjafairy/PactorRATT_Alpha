package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Puts together a custom way to send FEC. Each list offers only what goes with the choices above it, and one
 * with nothing to choose isn't shown.
 */
final class FecDialog extends JDialog {

    private final FecAbility ability;
    private final Row<Integer> level = new Row<>("level", "Level", Fec::level, Fec::levelName);
    private final Row<Integer> speed;
    private final Row<Fec.Cycle> cycle = new Row<>("cycle", "Cycle", Fec::cycle,
            value -> value == null ? "" : Fec.cycleName(value));
    private final Row<Integer> times = new Row<>("times", "Send each packet", Fec::times,
            value -> value == 1 ? "Once" : value + " times");
    private final List<Row<?>> rows;
    private final JLabel readers = new JLabel(" ");
    /** A label measures itself a little short on some screens, which cuts off its end. */
    private static final EmptyBorder ROOM = new EmptyBorder(0, 0, 0, 6);
    private Fec made;
    private boolean filling;

    /** @return null when the user cancelled */
    static Fec ask(Component over, FecAbility ability, Fec now) {
        FecDialog dialog = new FecDialog(over, ability, now);
        dialog.setLocationRelativeTo(over);
        dialog.setVisible(true);
        return dialog.made;
    }

    private FecDialog(Component over, FecAbility ability, Fec now) {
        super(SwingUtilities.getWindowAncestor(over), "Custom FEC", ModalityType.APPLICATION_MODAL);
        this.ability = ability;
        speed = new Row<>("speed", "Speed", Fec::speed, value -> new Fec(level.picked(), value, null, 1).speedName());
        rows = List.of(level, speed, cycle, times);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(12, 14, 4, 14));
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).addTo(form, i);
        }
        GridBagConstraints wide = new GridBagConstraints();
        wide.gridy = rows.size();
        wide.gridwidth = 2;
        wide.anchor = GridBagConstraints.LINE_START;
        wide.insets = new Insets(10, 0, 0, 0);
        readers.setBorder(ROOM);
        form.add(readers, wide);
        wide.gridy++;
        wide.insets = new Insets(2, 0, 4, 0);
        form.add(new JLabel("More repeats take longer, but more of them get through."), wide);

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton ok = new JButton("OK");
        ok.addActionListener(e -> {
            made = shown();
            dispose();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(ok);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        add(form, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(ok);
        fill(now);
        rows.forEach(row -> row.list.addActionListener(e -> {
            if (!filling) {
                fill(shown());
            }
        }));
    }

    private Fec shown() {
        return new Fec(level.picked(), speed.picked(), cycle.picked(), times.picked());
    }

    /** Fills each list from the top down, as near to {@code wanted} as the modem can do. */
    private void fill(Fec wanted) {
        filling = true;
        Predicate<Fec> fits = fec -> true;
        for (Row<?> row : rows) {
            fits = fits.and(row.fill(ability.custom().stream().filter(fits).toList(), wanted));
        }
        filling = false;
        readers.setText(shown().readableBy());
        pack();
    }

    /** One choice, with its name in front. */
    private static final class Row<T> {

        private record Item<T>(T value, String text) {
            @Override
            public String toString() {
                return text;
            }
        }

        private final Function<Fec, T> part;
        private final Function<T, String> text;
        private final JLabel label;
        private final JComboBox<Item<T>> list = new JComboBox<>();

        private Row(String name, String label, Function<Fec, T> part, Function<T, String> text) {
            this.part = part;
            this.text = text;
            this.label = new JLabel(label);
            this.label.setBorder(ROOM);
            list.setName(name);
        }

        private void addTo(JPanel form, int row) {
            GridBagConstraints at = new GridBagConstraints();
            at.gridy = row;
            at.anchor = GridBagConstraints.LINE_START;
            at.insets = new Insets(3, 0, 3, 10);
            form.add(label, at);
            at.fill = GridBagConstraints.HORIZONTAL;
            at.insets = new Insets(3, 0, 3, 0);
            form.add(list, at);
        }

        private T picked() {
            return list.getItemAt(list.getSelectedIndex()).value();
        }

        /** @return what goes with the choice that is now picked */
        private Predicate<Fec> fill(List<Fec> offered, Fec wanted) {
            list.removeAllItems();
            offered.stream().map(part).distinct().forEach(value -> {
                list.addItem(new Item<>(value, text.apply(value)));
                if (value != null && value.equals(part.apply(wanted))) {
                    list.setSelectedIndex(list.getItemCount() - 1);
                }
            });
            boolean choice = list.getItemCount() > 1;
            label.setVisible(choice);
            list.setVisible(choice);
            T now = picked();
            return fec -> now == null ? part.apply(fec) == null : now.equals(part.apply(fec));
        }
    }
}
