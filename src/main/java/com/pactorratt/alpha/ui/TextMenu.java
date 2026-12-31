package com.pactorratt.alpha.ui;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.text.JTextComponent;
import java.awt.Component;

/** The right-click menu of a text: the usual ones, and Clear last, behind a line, so nobody hits it by accident. */
class TextMenu extends JPopupMenu {

    private final JTextComponent text;
    private final JMenuItem cut;
    private final JMenuItem copy;
    private final JMenuItem paste;

    /** @param own what only this text has. It comes first. */
    TextMenu(JTextComponent text, Runnable clear, JMenuItem... own) {
        this.text = text;
        cut = Look.item("Cut", text::cut);
        copy = Look.item("Copy", text::copy);
        paste = Look.item("Paste", text::paste);
        for (JMenuItem item : own) {
            add(item);
        }
        if (text.isEditable()) {
            add(cut);
        }
        add(copy);
        if (text.isEditable()) {
            add(paste);
        }
        add(Look.item("Select all", () -> {
            // Without the focus, it wouldn't show what is selected.
            text.requestFocusInWindow();
            text.selectAll();
        }));
        addSeparator();
        add(Look.item("Clear", clear));
    }

    boolean hasSelection() {
        return text.getSelectionStart() < text.getSelectionEnd();
    }

    @Override
    public void show(Component invoker, int x, int y) {
        cut.setEnabled(text.isEditable() && hasSelection());
        copy.setEnabled(hasSelection());
        paste.setEnabled(text.isEditable());
        super.show(invoker, x, y);
    }
}
