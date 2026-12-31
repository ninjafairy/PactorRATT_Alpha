package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemOption;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextField;
import java.awt.Component;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/** The control that sets one of a modem's options, for the settings and the startup prompt. */
final class OptionEditor<T> {

    private static final int LIST_WIDTH = 200;

    final ModemOption<T> option;
    private final JComponent control;
    /** The user's choice, as the option's own type. */
    private final Supplier<Object> read;

    OptionEditor(ModemOption<T> option, T value) {
        this(option, value, null);
    }

    /** @param modemsOwn shown when there is no value, or null. Left as it is, there still is none. */
    OptionEditor(ModemOption<T> option, T value, Object modemsOwn) {
        this.option = option;
        switch (option.kind()) {
            case COM_PORT -> {
                PortList ports = new PortList((String) value);
                control = Look.fix(ports, LIST_WIDTH);
                read = ports::port;
            }
            case CHOICE -> {
                JComboBox<Object> choices = list(option.choices(), value, option::shown);
                control = choices;
                read = choices::getSelectedItem;
            }
            case NUMBER -> {
                if (option.choices().isEmpty()) {
                    String shown = value != null ? value.toString() : modemsOwn != null ? modemsOwn.toString() : "";
                    JTextField number = new JTextField(shown, 5);
                    control = number;
                    read = () -> {
                        String typed = number.getText().trim();
                        if (option.standard() == null && (typed.isEmpty() || value == null && typed.equals(shown))) {
                            return null;
                        }
                        try {
                            return Integer.valueOf(typed);
                        } catch (NumberFormatException e) {
                            return value;
                        }
                    };
                } else {
                    JComboBox<Object> offered = list(option.choices(), value, option::shown);
                    control = offered;
                    read = offered::getSelectedItem;
                }
            }
            case SWITCH -> {
                JCheckBox box = Form.check(option.beside(), Boolean.TRUE.equals(value));
                control = box;
                read = box::isSelected;
            }
            default -> {
                JTextField text = new JTextField(String.valueOf(value), 20);
                control = text;
                read = text::getText;
            }
        }
        // Lets a test build find it. Nothing in the program reads it.
        control.setName(option.key());
    }

    private static JComboBox<Object> list(List<?> choices, Object value, Function<Object, String> shown) {
        JComboBox<Object> list = new JComboBox<>(choices.toArray());
        if (!choices.contains(value)) {
            list.addItem(value);
        }
        list.setSelectedItem(value);
        list.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> in, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(in, shown.apply(value), index, selected, focus);
            }
        });
        return Look.fix(list, LIST_WIDTH);
    }

    /** Safe, because each control above gives its option's own type. */
    @SuppressWarnings("unchecked")
    T value() {
        return (T) read.get();
    }

    /** Adds the option as the next row. */
    void addTo(Form form) {
        String tip = option.tip().isEmpty() ? null : option.tip();
        if (option.beside().isEmpty() || control instanceof JCheckBox) {
            form.row(option.label(), tip, control);
        } else {
            form.row(option.label(), tip, control, new JLabel(option.beside()));
        }
    }
}
