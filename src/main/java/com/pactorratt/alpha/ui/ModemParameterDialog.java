package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemParameter.Access;
import com.pactorratt.alpha.modem.ModemParameter.Choice;
import com.pactorratt.alpha.modem.ModemParameters;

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
import java.awt.Font;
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
    /** Room for the longest label. */
    private static final int LABELS = 140;

    private final ModemParameters parameters;
    private final ModemParameter parameter;
    private final JLabel problem = new JLabel(" ");
    private final Form form = new Form(LABELS);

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
            form.row("On the modem", null, value(shown(modems, "not known yet")));
        }
        if (!parameter.factory().isEmpty()) {
            form.row(parameters.modemShowsThem() ? "Factory" : "Standard", null, value(shown(parameter.factory(), "")));
        }
        if (!parameter.allowed().isEmpty() && !locked) {
            form.row("Allowed", null, new JLabel(parameter.allowed()));
        }
        if (usual != null) {
            form.row(parameter.changeable() ? "PactorRATT's default" : "PactorRATT sets", null, value(shown(usual, "")));
        }
        if (locked && chosen != null) {
            form.row("You chose", null, value(shown(chosen, "")));
        }
        if (parameter.why() != null) {
            form.text(why(locked));
        }

        JButton leave = parameter.changeable() ? leave(chosen, usual, choose) : null;
        JComponent control = null;
        JPanel buttons;
        if (locked) {
            buttons = Look.buttons(this, leave, Look.button("Close", this::dispose));
        } else {
            String first = chosen != null ? chosen : usual != null ? usual : modems != null ? modems : parameter.factory();
            Supplier<String> typed;
            if (parameter.choices().isEmpty()) {
                JTextField field = new JTextField(first, first.length() > FIELD_COLUMNS ? TEXT_COLUMNS : FIELD_COLUMNS);
                typed = () -> field.getText().strip().replaceAll("\\s+", " ");
                control = field;
            } else {
                JComboBox<Choice> list = choices(first);
                typed = () -> list.getItemAt(list.getSelectedIndex()).value();
                control = list;
            }
            control.setName("value");
            form.row("New value for PactorRATT", null, control);
            problem.setForeground(WRONG);
            problem.setName("problem");
            form.row("", null, problem);
            String shown = typed.get();
            buttons = Look.buttons(this, leave, Look.button("Save", () -> save(typed.get(), shown, chosen, choose)),
                    Look.button("Cancel", this::dispose));
        }

        setLayout(new BorderLayout());
        if (!parameter.manual().isEmpty()) {
            add(manual(), BorderLayout.CENTER);
        }
        JPanel below = new JPanel(new BorderLayout());
        below.add(form, BorderLayout.CENTER);
        below.add(buttons, BorderLayout.SOUTH);
        add(below, BorderLayout.SOUTH);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        Look.finish(this, owner);
        if (control != null) {
            control.requestFocusInWindow();
        }
    }

    private String shown(String value, String unknown) {
        return ModemParametersDialog.shown(parameter, value, unknown);
    }

    private JPanel manual() {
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
        JPanel around = new JPanel(new BorderLayout());
        around.setBorder(new EmptyBorder(Look.EDGE, Look.EDGE, 0, Look.EDGE));
        around.add(scroll);
        return around;
    }

    /** Why it is locked, or what can go wrong. */
    private JTextArea why(boolean locked) {
        boolean risky = parameter.access() == Access.RISKY;
        JTextArea why = Look.wrapped((risky ? "What can go wrong: " : parameter.access() == Access.LOCKED ? "Locked: " : "")
                + parameter.why() + (risky && locked ? "\nTo change it, tick Unlock risky settings below the list first." : ""), WIDTH);
        why.setName("why");
        if (risky) {
            why.setForeground(UiColors.RISK);
        }
        return why;
    }

    /** A text of the modem's can be longer than the window is wide. */
    private static JComponent value(String text) {
        return text.length() > LONGEST_VALUE ? Look.wrapped(text, VALUE_WIDTH) : new JLabel(text);
    }

    /** @param first what it shows */
    private JComboBox<Choice> choices(String first) {
        JComboBox<Choice> list = new JComboBox<>(parameter.choices().toArray(Choice[]::new));
        Choice now = parameter.choices().stream().filter(c -> c.value().equals(first)).findFirst().orElse(null);
        if (now == null) {
            // The modem can have one that isn't in its manual.
            now = new Choice(first, "");
            list.addItem(now);
        }
        list.setSelectedItem(now);
        // On a screen at 125 %, it asks for too little.
        return Look.fix(list, list.getPreferredSize().width * 21 / 20 + Look.ROUNDING);
    }

    /** @param shown what the window opened with */
    private void save(String value, String shown, String chosen, Consumer<String> choose) {
        boolean same = value.equals(chosen) || chosen == null && value.equals(shown);
        if (same || fits(value)) {
            dispose();
            if (!same) {
                choose.accept(value);
            }
        }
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
}
