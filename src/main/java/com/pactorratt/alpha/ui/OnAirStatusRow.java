package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.onair.StatusText;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;

/**
 * The status text for on-air reports, under the frequency. Only there while reports are on.
 *
 * <p>Enter, or a click on something else in this window, accepts the text. Esc puts the old one back. Another window
 * that comes up in the middle of typing changes nothing, so half a text never goes out.
 */
final class OnAirStatusRow extends JPanel {

    private final AppController app;
    private final JTextField box = new JTextField(12);
    private final JLabel hint = new JLabel("Press Enter");

    OnAirStatusRow(AppController app) {
        this.app = app;
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setBackground(UiColors.PANEL_BG);
        setBorder(BorderFactory.createEmptyBorder(0, 5, 4, 5));
        setAlignmentX(Component.LEFT_ALIGNMENT);
        // Test builds find it by this.
        box.setName("onAirStatus");
        box.setToolTipText("Shown beside your callsign on the public list. Up to " + StatusText.LONGEST
                + " letters, digits and . , ? ! ' - : / ( ) @ # + = % *");
        box.getAccessibleContext().setAccessibleName("On-air status");
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));

        JLabel label = new JLabel("On-air status");
        label.setLabelFor(box);
        add(label);
        add(Box.createHorizontalStrut(6));
        add(box);
        add(Box.createHorizontalStrut(6));
        add(hint);

        ((AbstractDocument) box.getDocument()).setDocumentFilter(new OnlyAllowed());
        box.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                showHint();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                showHint();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        box.addActionListener(e -> accept());
        box.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "oldStatus");
        box.getActionMap().put("oldStatus", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                box.setText(app.onAirStatus());
            }
        });
        box.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                // Temporary when another window came up. The focus is back here after that.
                if (!e.isTemporary()) {
                    accept();
                }
            }
        });
        box.setText(app.onAirStatus());
        refresh();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    /** After on-air reports were turned on or off. EDT. */
    void refresh() {
        setVisible(app.config().isOnAirReports());
        showHint();
    }

    private void accept() {
        app.setOnAirStatus(box.getText());
        if (!box.getText().equals(app.onAirStatus())) {
            box.setText(app.onAirStatus());
        }
        showHint();
    }

    private void showHint() {
        hint.setVisible(!StatusText.tidy(box.getText()).equals(app.onAirStatus()));
    }

    /** Drops what can't be sent, also from pasted text, and what is too long. */
    private static final class OnlyAllowed extends DocumentFilter {
        @Override
        public void insertString(FilterBypass all, int at, String text, AttributeSet style) throws BadLocationException {
            replace(all, at, 0, text, style);
        }

        @Override
        public void replace(FilterBypass all, int at, int length, String text, AttributeSet style)
                throws BadLocationException {
            String kept = StatusText.allowed(text);
            int room = StatusText.LONGEST - (all.getDocument().getLength() - length);
            all.replace(at, length, kept.substring(0, Math.min(kept.length(), Math.max(0, room))), style);
        }
    }
}
