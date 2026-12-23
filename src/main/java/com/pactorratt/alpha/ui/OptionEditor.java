package com.pactorratt.alpha.ui;

import com.fazecast.jSerialComm.SerialPort;
import com.pactorratt.alpha.modem.ModemOption;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.util.function.Supplier;

/** The control that sets one of a modem's options, for the Modem settings and the startup prompt. */
final class OptionEditor<T> {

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
                JComboBox<String> ports = new JComboBox<>();
                ports.setEditable(true);
                try {
                    for (SerialPort port : SerialPort.getCommPorts()) {
                        ports.addItem(port.getSystemPortName());
                    }
                } catch (Throwable t) {
                    ports.setToolTipText("Could not list serial ports. You can still type a port name (e.g. COM3).");
                }
                ports.setSelectedItem(value);
                control = ports;
                read = () -> {
                    Object typed = ports.getEditor().getItem();
                    return typed == null ? "" : typed.toString().trim();
                };
            }
            case CHOICE -> {
                JComboBox<Object> choices = new JComboBox<>(option.choices().toArray());
                choices.setSelectedItem(value);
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
                    JComboBox<Object> offered = new JComboBox<>(option.choices().toArray());
                    if (!option.choices().contains(value)) {
                        offered.addItem(value);
                    }
                    offered.setSelectedItem(value);
                    control = offered;
                    read = offered::getSelectedItem;
                }
            }
            case SWITCH -> {
                JCheckBox box = new JCheckBox(option.label(), Boolean.TRUE.equals(value));
                control = box;
                read = box::isSelected;
            }
            default -> {
                JTextField text = new JTextField(String.valueOf(value), 20);
                control = text;
                read = text::getText;
            }
        }
        if (!option.tip().isEmpty()) {
            control.setToolTipText(option.tip());
        }
        // Lets a test build find it. Nothing in the program reads it.
        control.setName(option.key());
    }

    /** Safe, because each control above gives its option's own type. */
    @SuppressWarnings("unchecked")
    T value() {
        return (T) read.get();
    }

    /** Adds the option as row {@code y} of a two-column grid. */
    void addTo(JPanel grid, int y) {
        GridBagConstraints at = new GridBagConstraints();
        at.gridy = y;
        at.anchor = GridBagConstraints.WEST;
        at.insets = new Insets(4, 0, 4, 10);
        if (control instanceof JCheckBox) {
            at.gridwidth = 2;
            grid.add(control, at);
            return;
        }
        JLabel label = new JLabel(option.label());
        label.setToolTipText(control.getToolTipText());
        grid.add(label, at);
        at.gridx = 1;
        at.weightx = 1;
        at.insets = new Insets(4, 0, 4, 0);
        if (control instanceof JComboBox) {
            // As wide as the widest. A short value doesn't fit in the width a combo box asks for.
            at.fill = GridBagConstraints.HORIZONTAL;
            grid.add(control, at);
            return;
        }
        // At its own width, not stretched across the row.
        JPanel holder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        holder.add(control);
        grid.add(holder, at);
    }
}
