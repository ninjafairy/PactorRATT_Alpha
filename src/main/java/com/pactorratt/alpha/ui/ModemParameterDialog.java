package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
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
import javax.swing.UIManager;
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

/**
 * One of the modem's settings: what the manual says about it, what it may be, and why it is locked or what can go wrong
 * with it. Takes a new value unless it is locked. Going back to what PactorRATT sets always works.
 */
final class ModemParameterDialog extends JDialog {

    private static final Color WRONG = new Color(0xB00020);
    private static final int WIDTH = 620;
    private static final int FIELD_COLUMNS = 10;
    private static final int TEXT_COLUMNS = 40;
    /** In characters. A longer value goes over several lines. */
    private static final int LONGEST_VALUE = 70;
    private static final int VALUE_WIDTH = 440;

    private final ModemParameters parameters;
    private final ModemParameter parameter;
    private final JLabel problem = new JLabel(" ");
    private final JPanel form = new JPanel(new GridBagLayout());
    private int row;

    /**
     * @param locked only shows it
     * @param choose gets the new value, or null to go back to what is used without a choice. Not called when nothing changed.
     */
    ModemParameterDialog(Window owner, ModemParameters parameters, ModemParameter parameter, boolean locked,
                         Consumer<String> choose) {
        super(owner, parameter.key() + " – " + parameter.name(), ModalityType.APPLICATION_MODAL);
        this.parameters = parameters;
        this.parameter = parameter;
        String modems = parameters.modems(parameter);
        String chosen = parameters.chosen(parameter);
        String usual = parameters.usual(parameter);

        if (parameters.modemShowsThem()) {
            addRow("On the modem", value(shown(modems, "not known yet")));
        }
        if (!parameter.factory().isEmpty()) {
            addRow(parameters.modemShowsThem() ? "Factory" : "Standard", value(shown(parameter.factory(), "")));
        }
        if (!parameter.allowed().isEmpty() && !locked) {
            addRow("Allowed", new JLabel(parameter.allowed()));
        }
        if (usual != null) {
            addRow(parameter.changeable() ? "PactorRATT's default" : "PactorRATT sets", value(shown(usual, "")));
        }
        if (locked && chosen != null) {
            addRow("You chose", value(shown(chosen, "")));
        }
        if (parameter.why() != null) {
            addWide(why(locked));
        }

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JComponent control = null;
        if (locked) {
            JButton close = new JButton("Close");
            close.addActionListener(e -> dispose());
            right.add(close);
            getRootPane().setDefaultButton(close);
        } else {
            control = addControl(chosen != null ? chosen : usual != null ? usual : modems != null ? modems
                    : parameter.factory(), chosen, choose, right);
        }
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(new EmptyBorder(8, 0, 0, 0));
        if (parameter.changeable()) {
            buttons.add(leave(chosen, usual, choose), BorderLayout.WEST);
        }
        buttons.add(right, BorderLayout.EAST);

        form.setBorder(new EmptyBorder(10, 0, 0, 0));
        JPanel below = new JPanel(new BorderLayout());
        below.add(form, BorderLayout.WEST);
        below.add(buttons, BorderLayout.SOUTH);
        JPanel all = new JPanel(new BorderLayout());
        all.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        if (!parameter.manual().isEmpty()) {
            all.add(manual(), BorderLayout.CENTER);
        }
        all.add(below, BorderLayout.SOUTH);
        setContentPane(all);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(owner);
        if (control != null) {
            control.requestFocusInWindow();
        }
    }

    private String shown(String value, String unknown) {
        return ModemParametersDialog.shown(parameter, value, unknown);
    }

    private JScrollPane manual() {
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
        scroll.setPreferredSize(new Dimension(WIDTH, 300));
        return scroll;
    }

    /** Why it is locked, or what can go wrong. */
    private JTextArea why(boolean locked) {
        boolean risky = parameter.access() == Access.RISKY;
        JTextArea why = wrapping((risky ? "What can go wrong: " : parameter.access() == Access.LOCKED ? "Locked: " : "")
                + parameter.why() + (risky && locked ? "\nTo change it, tick Unlock risky settings below the list first." : ""), WIDTH);
        why.setName("why");
        if (risky) {
            why.setForeground(UiColors.RISK);
        }
        return why;
    }

    /** A text of the modem's can be longer than the window is wide. */
    private static JComponent value(String text) {
        return text.length() > LONGEST_VALUE ? wrapping(text, VALUE_WIDTH) : new JLabel(text);
    }

    /** Looks like a label, but goes over as many lines as it needs. */
    private static JTextArea wrapping(String text, int width) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFont(UIManager.getFont("Label.font"));
        // Only with a width does it know how high it gets.
        area.setSize(width, Short.MAX_VALUE);
        area.setPreferredSize(new Dimension(width, area.getPreferredSize().height));
        return area;
    }

    /** @param first what it shows @return where the user picks or types the new value */
    private JComponent addControl(String first, String chosen, Consumer<String> choose, JPanel buttons) {
        JComponent control;
        Supplier<String> typed;
        if (parameter.choices().isEmpty()) {
            JTextField field = new JTextField(first, first.length() > FIELD_COLUMNS ? TEXT_COLUMNS : FIELD_COLUMNS);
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
        String shown = typed.get();
        addRow("New value for PactorRATT", control);
        problem.setForeground(WRONG);
        problem.setName("problem");
        addWide(problem);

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
        buttons.add(cancel);
        buttons.add(enter);
        getRootPane().setDefaultButton(enter);
        return control;
    }

    /** Takes the user's choice back. */
    private JButton leave(String chosen, String usual, Consumer<String> choose) {
        boolean shows = parameters.modemShowsThem();
        JButton leave = new JButton(usual != null ? "Use PactorRATT's" : shows ? "Use the modem's own" : "Use the standard");
        leave.setToolTipText(usual == null && shows ? "PactorRATT then leaves this setting as it is on the modem." : null);
        leave.setEnabled(chosen != null);
        leave.addActionListener(e -> {
            dispose();
            choose.accept(null);
        });
        return leave;
    }

    private boolean fits(String value) {
        String why = parameters.problem(parameter, value);
        problem.setText(why == null ? " " : why);
        if (why != null) {
            pack();
        }
        return why == null;
    }

    private void addRow(String label, JComponent value) {
        GridBagConstraints at = new GridBagConstraints();
        at.gridy = row++;
        at.anchor = GridBagConstraints.LINE_START;
        at.insets = new Insets(3, 0, 3, 14);
        form.add(new JLabel(label), at);
        at.insets = new Insets(3, 0, 3, 6);
        form.add(value, at);
    }

    private void addWide(JComponent text) {
        GridBagConstraints wide = new GridBagConstraints();
        wide.gridy = row++;
        wide.gridwidth = 2;
        wide.anchor = GridBagConstraints.LINE_START;
        wide.insets = new Insets(3, 0, 3, 0);
        form.add(text, wide);
    }
}
