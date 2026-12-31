package com.pactorratt.alpha.ui;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.Objects;

/** Rows of a label and what belongs to it. All labels start at one edge, and everything else at a second one. */
final class Form extends JPanel {

    /** Room for the longest label in the settings, so that the fields start at the same place on every page. */
    static final int LABELS = 142;
    private static final int LEAST_ROW = 26;
    /** As high as a button. With Windows at 125 %, a list of any other height loses the line at its bottom in some rows. */
    private static final int LIST_HEIGHT = 21;

    private final int labels;
    /** The label of the row above. */
    private String above = "";
    private boolean hasNew;

    Form() {
        this(LABELS);
    }

    /** @param labels how wide the labels are */
    Form(int labels) {
        this.labels = labels;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(Look.EDGE - 2, 0, 4, 0));
    }

    /**
     * What keeps its own width.
     *
     * @param label only shown when the row above has another one
     * @param tip   for the label too, and for every part that has none of its own; or null
     */
    Row row(String label, String tip, JComponent... parts) {
        return add(new Row(shown(label), tip, false, false, parts));
    }

    /** One field that takes the rest of the line. */
    Row wide(String label, String tip, JComponent field) {
        return add(new Row(shown(label), tip, true, false, field));
    }

    /** Several lines of text. */
    Row lines(String label, String tip, JTextArea area) {
        area.setToolTipText(tip);
        return add(new Row(shown(label), tip, true, true, new JScrollPane(area)));
    }

    /** A text over the whole width. */
    void text(JComponent text) {
        above = "";
        JPanel line = new JPanel(new BorderLayout());
        line.setBorder(BorderFactory.createEmptyBorder(6, Look.EDGE, 4, Look.EDGE));
        line.setAlignmentX(LEFT_ALIGNMENT);
        line.add(text, BorderLayout.WEST);
        super.add(line);
    }

    void gap() {
        above = "";
        add(Box.createVerticalStrut(8));
    }

    void heading(String text) {
        above = "";
        JLabel label = new JLabel(text);
        label.setFont(Look.bold());
        JPanel line = new JPanel();
        line.setLayout(new BoxLayout(line, BoxLayout.X_AXIS));
        line.setBorder(BorderFactory.createEmptyBorder(6, Look.EDGE, 2, Look.EDGE));
        line.setAlignmentX(LEFT_ALIGNMENT);
        line.add(label);
        line.add(Box.createHorizontalGlue());
        add(line);
    }

    private String shown(String label) {
        String shown = label.equals(above) ? "" : label;
        above = label;
        return shown;
    }

    private Row add(Row row) {
        super.add(row);
        return row;
    }

    @Override
    public void removeAll() {
        super.removeAll();
        above = "";
    }

    /** Whether a setting here is marked as new. */
    boolean hasNew() {
        return hasNew;
    }

    static JTextArea area(String text, int rows) {
        JTextArea area = new JTextArea(text, rows, 34);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(Look.typed());
        area.setCaretPosition(0);
        return area;
    }

    static JSpinner number(int value, int least, int most) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, least, most, 1));
        ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setColumns(3);
        return spinner;
    }

    static JCheckBox check(String label, boolean on) {
        return flush(new JCheckBox(label, on));
    }

    /** One of them can be picked. */
    static JRadioButton[] choice(int picked, String... labels) {
        ButtonGroup group = new ButtonGroup();
        JRadioButton[] all = new JRadioButton[labels.length];
        for (int i = 0; i < labels.length; i++) {
            all[i] = flush(new JRadioButton(labels[i], i == picked));
            group.add(all[i]);
        }
        return all;
    }

    /** Without the space that Windows leaves around it, the box lines up with the fields above and below. */
    static <T extends AbstractButton> T flush(T button) {
        button.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        return button;
    }

    final class Row extends JPanel {

        private final String tip;
        private final boolean wide;
        private final boolean top;
        private final JComponent[] parts;
        private boolean grows;

        private Row(String label, String tip, boolean wide, boolean top, JComponent... parts) {
            this.tip = tip;
            this.wide = wide;
            this.top = top;
            this.parts = parts;
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            setBorder(BorderFactory.createEmptyBorder(2, Look.EDGE, 2, Look.EDGE));
            setAlignmentX(LEFT_ALIGNMENT);
            JLabel name = Look.fix(new JLabel(label), labels);
            name.setToolTipText(tip);
            if (top) {
                name.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
                name.setMaximumSize(new Dimension(labels, 18));
                name.setPreferredSize(new Dimension(labels, 18));
            }
            name.setAlignmentY(top ? TOP_ALIGNMENT : CENTER_ALIGNMENT);
            if (parts.length > 0) {
                name.setLabelFor(parts[0]);
            }
            add(name);
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    add(Box.createHorizontalStrut(parts[i] instanceof JLabel ? 6 : 14));
                }
                parts[i].setAlignmentY(top ? TOP_ALIGNMENT : CENTER_ALIGNMENT);
                if (parts[i].getToolTipText() == null) {
                    parts[i].setToolTipText(tip);
                }
                add(parts[i]);
            }
            if (!wide) {
                add(Box.createHorizontalGlue());
            }
        }

        /**
         * Marks a new setting in light green, and its page with it. The mark stays until the user wants it gone, which they
         * decide with each release.
         *
         * @param version the first one that has the setting
         */
        void isNew(String version) {
            hasNew = true;
            Look.keepBackground(this, UiColors.NEW_SETTING);
            String note = "New in " + version + ".";
            String marked = tip == null ? note : tip.startsWith("<html>")
                    ? "<html>" + note + " " + tip.substring("<html>".length()) : note + " " + tip;
            for (Component c : getComponents()) {
                // One with a tip of its own keeps it.
                if (c instanceof JComponent part && Objects.equals(part.getToolTipText(), tip)) {
                    part.setToolTipText(marked);
                }
            }
            setToolTipText(marked);
        }

        @Override
        public void addNotify() {
            super.addNotify();
            // Only now is it known how wide text comes out on this screen.
            for (JComponent part : parts) {
                Dimension size = part.getPreferredSize();
                int height = part instanceof JComboBox ? LIST_HEIGHT : size.height;
                part.setMaximumSize(new Dimension(wide ? Integer.MAX_VALUE : size.width, top ? Integer.MAX_VALUE : height));
            }
        }

        /** Gets the room that a larger window has to spare. */
        void grows() {
            grows = true;
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            return new Dimension(size.width, Math.max(LEAST_ROW, size.height));
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, grows ? Integer.MAX_VALUE : getPreferredSize().height);
        }
    }
}
