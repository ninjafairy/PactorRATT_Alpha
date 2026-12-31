package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.FecMode;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import java.awt.Dimension;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Picks how to send FEC: one of the modem's named ways, or the user's own, which a button changes. Shows only
 * what the modem can do.
 */
final class FecPicker extends JPanel {

    private final Consumer<Fec> ownChanged;
    private final Map<String, JRadioButton> buttons = new LinkedHashMap<>();
    private FecAbility ability = FecAbility.NONE;
    private Fec own;

    /** @param ownChanged told when the user has made another custom one */
    FecPicker(Consumer<Fec> ownChanged) {
        this.ownChanged = ownChanged;
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setOpaque(false);
    }

    /** Offers what the modem can do. What was picked stays picked if it is still there. */
    void offer(FecAbility ability, Fec own) {
        String before = picked();
        this.ability = ability;
        this.own = own;
        removeAll();
        buttons.clear();
        ButtonGroup group = new ButtonGroup();
        for (FecMode mode : ability.modes()) {
            add(group, mode.name(), mode.tip());
        }
        if (!ability.custom().isEmpty()) {
            add(group, FecAbility.CUSTOM, "");
            JButton change = new JButton("Change\u2026");
            change.setName("changeFec");
            change.setToolTipText("Make your own FEC from what this modem can do");
            change.addActionListener(e -> change());
            add(Box.createHorizontalStrut(8));
            add(change);
            showOwn();
        }
        if (ability.any()) {
            pick(before);
        }
        // With one way there is nothing to pick.
        setVisible(buttons.size() > 1);
        revalidate();
        repaint();
    }

    private void add(ButtonGroup group, String name, String tip) {
        if (!buttons.isEmpty()) {
            add(Box.createHorizontalStrut(14));
        }
        JRadioButton button = Form.flush(new JRadioButton(name));
        button.setName(name);
        button.setToolTipText(tip.isEmpty() ? null : tip);
        button.setOpaque(false);
        group.add(button);
        add(button);
        buttons.put(name, button);
    }

    /** Another custom FEC can have a longer name. */
    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    private void showOwn() {
        JRadioButton button = buttons.get(FecAbility.CUSTOM);
        button.setText(FecAbility.CUSTOM + ": " + own.label());
        button.setToolTipText(own.readableBy());
    }

    private void change() {
        Fec made = FecDialog.ask(this, ability, own);
        if (made == null) {
            return;
        }
        own = made;
        showOwn();
        pick(FecAbility.CUSTOM);
        revalidate();
        ownChanged.accept(made);
    }

    /** Picks the standard one if there is none with this name. */
    void pick(String name) {
        buttons.getOrDefault(name, buttons.get(ability.standard().name())).setSelected(true);
    }

    /** Empty before anything was offered. */
    String picked() {
        return buttons.entrySet().stream().filter(b -> b.getValue().isSelected()).map(Map.Entry::getKey)
                .findFirst().orElse("");
    }

    Fec own() {
        return own;
    }

    /** What to send. */
    Fec fec() {
        return ability.picked(picked(), own);
    }
}
