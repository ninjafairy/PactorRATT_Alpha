package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Choice;
import com.pactorratt.alpha.modem.ModemParameters;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Changes one of the modem's settings: what the manual says about it, what it may be, and a new value. */
final class ModemParameterDialog extends JDialog {

    private static final Color WRONG = new Color(0xB00020);

    private final ModemParameters parameters;
    private final ModemParameter parameter;
    private final JLabel problem = new JLabel(" ");
    private final Supplier<String> typed;
    /** What the control showed first. */
    private final String shown;

    /** @param choose gets the new value, or null to leave it to the modem. Not called when nothing changed. */
    ModemParameterDialog(Window owner, ModemParameters parameters, ModemParameter parameter, Consumer<String> choose) {
        super(owner, parameter.key() + " – " + parameter.name(), ModalityType.APPLICATION_MODAL);
        this.parameters = parameters;
        this.parameter = parameter;
        String modems = parameters.modems(parameter);
        String chosen = parameters.chosen(parameter);
        String usual = parameters.usual(parameter);

        JTextArea manual = new JTextArea(parameter.manual());
        manual.setEditable(false);
        manual.setLineWrap(true);
        manual.setWrapStyleWord(true);
        // Keeps the manual's tables straight.
        manual.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        manual.setBorder(new EmptyBorder(6, 8, 6, 8));
        manual.setCaretPosition(0);
        manual.setName("manual");
        JScrollPane scroll = new JScrollPane(manual);
        scroll.setPreferredSize(new Dimension(620, 300));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(10, 0, 0, 0));
        int row = 0;
        if (parameters.modemShowsThem()) {
            addRow(form, row++, "On the modem",
                    new JLabel(ModemParametersDialog.shown(parameter, modems, "not known yet")));
        }
        addRow(form, row++, parameters.modemShowsThem() ? "Factory" : "Standard",
                new JLabel(ModemParametersDialog.shown(parameter, parameter.factory(), "")));
        addRow(form, row++, "Allowed", new JLabel(parameter.allowed()));

        if (usual != null) {
            addRow(form, row++, "PactorRATT sets", new JLabel(ModemParametersDialog.shown(parameter, usual, "")));
        }

        String first = chosen != null ? chosen : usual != null ? usual : modems != null ? modems : parameter.factory();
        JComponent control;
        if (parameter.choices().isEmpty()) {
            JTextField field = new JTextField(first, 10);
            typed = () -> field.getText().strip().replaceAll("\\s+", " ");
            control = field;
        } else {
            JComboBox<Choice> list = new JComboBox<>(parameter.choices().toArray(Choice[]::new));
            Choice now = parameter.choices().stream().filter(c -> c.value().equals(first)).findFirst().orElse(null);
            if (now == null) {
                // The modem can have one that isn't in its manual.
                now = new Choice(first, "");
                list.addItem(now);
            }
            list.setSelectedItem(now);
            typed = () -> list.getItemAt(list.getSelectedIndex()).value();
            control = list;
        }
        control.setName("value");
        shown = typed.get();
        addRow(form, row++, "New value for PactorRATT", control);
        problem.setForeground(WRONG);
        problem.setName("problem");
        GridBagConstraints wide = new GridBagConstraints();
        wide.gridy = row;
        wide.gridwidth = 2;
        wide.anchor = GridBagConstraints.LINE_START;
        form.add(problem, wide);

        JButton leave = new JButton(usual != null ? "Use PactorRATT's" : parameters.modemShowsThem() ? "Use the modem's own"
                : "Use the standard");
        leave.setToolTipText(usual == null && parameters.modemShowsThem()
                ? "PactorRATT then leaves this setting as it is on the modem." : null);
        leave.setEnabled(chosen != null);
        leave.addActionListener(e -> {
            dispose();
            choose.accept(null);
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton enter = new JButton("Enter");
        enter.addActionListener(e -> {
            String value = typed.get();
            boolean same = value.equals(chosen) || chosen == null && value.equals(shown);
            if (same || fits(value)) {
                dispose();
                if (!same) {
                    choose.accept(value);
                }
            }
        });
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.add(cancel);
        right.add(enter);
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(new EmptyBorder(8, 0, 0, 0));
        buttons.add(leave, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);

        JPanel below = new JPanel(new BorderLayout());
        below.add(form, BorderLayout.WEST);
        below.add(buttons, BorderLayout.SOUTH);
        JPanel all = new JPanel(new BorderLayout());
        all.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        all.add(scroll, BorderLayout.CENTER);
        all.add(below, BorderLayout.SOUTH);
        setContentPane(all);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getRootPane().setDefaultButton(enter);
        pack();
        setLocationRelativeTo(owner);
        control.requestFocusInWindow();
    }

    private boolean fits(String value) {
        String why = parameters.problem(parameter, value);
        problem.setText(why == null ? " " : why);
        if (why != null) {
            pack();
        }
        return why == null;
    }

    private static void addRow(JPanel form, int row, String label, JComponent value) {
        GridBagConstraints at = new GridBagConstraints();
        at.gridy = row;
        at.anchor = GridBagConstraints.LINE_START;
        at.insets = new Insets(3, 0, 3, 14);
        form.add(new JLabel(label), at);
        at.insets = new Insets(3, 0, 3, 6);
        form.add(value, at);
    }
}
