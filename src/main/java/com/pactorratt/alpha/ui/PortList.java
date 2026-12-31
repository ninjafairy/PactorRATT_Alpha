package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.serial.ComPorts;
import com.pactorratt.alpha.serial.ComPorts.ComPort;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import java.util.function.Supplier;

/**
 * The PC's COM ports to pick from, each with the name Windows has for it. Nothing can be typed. It looks for ports again
 * each time it is opened, and only has those that can't be a modem once the user asks for all.
 */
final class PortList extends JComboBox<String> {

    /** The last in the list while there are ports it leaves out. */
    static final String SHOW_ALL = "Show all ports";

    private final Supplier<List<ComPort>> pc;
    private List<ComPort> found = List.of();
    private boolean showAll;
    private boolean layingOut;

    /** @param saved picked if the PC has it. With none saved, the only port that can be a modem is. */
    PortList(String saved) {
        this(saved, ComPorts::list);
    }

    PortList(String saved, Supplier<List<ComPort>> pc) {
        this.pc = pc;
        setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> in, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(in, shown(value), index, selected, focus);
                setBorder(BorderFactory.createEmptyBorder(1, 3, 1, 8));
                return this;
            }
        });
        String port = saved == null ? "" : saved.strip();
        look(port);
        List<ComPort> modems = found.stream().filter(ComPort::canBeModem).toList();
        if (port.isEmpty() && modems.size() == 1) {
            setSelectedItem(modems.getFirst().name());
        }
        addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                look(port());
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });
    }

    /** The name of the picked port, or empty. */
    String port() {
        return getSelectedItem() == null ? "" : getSelectedItem().toString();
    }

    /** Lists the ports there are now. {@code picked} stays picked if it is one of them. */
    private void look(String picked) {
        try {
            found = pc.get();
        } catch (Throwable t) {
            // The library's native part may not load. Nobody knows then that the picked port has gone.
            found = picked.isEmpty() ? List.of() : List.of(new ComPort(picked, ""));
        }
        showAll |= found.stream().anyMatch(port -> port.name().equals(picked) && !port.canBeModem());
        DefaultComboBoxModel<String> ports = new DefaultComboBoxModel<>();
        found.stream().filter(port -> showAll || port.canBeModem()).forEach(port -> ports.addElement(port.name()));
        boolean isThere = ports.getIndexOf(picked) >= 0;
        if (ports.getSize() < found.size()) {
            ports.addElement(SHOW_ALL);
        }
        ports.setSelectedItem(isThere ? picked : null);
        setModel(ports);
    }

    private String shown(Object value) {
        if (value == null) {
            return found.isEmpty() ? "No ports found" : "Select a port";
        }
        return found.stream().filter(port -> port.name().equals(value) && !port.description().isEmpty())
                .findFirst().map(port -> port.name() + " — " + port.description()).orElse(value.toString());
    }

    /** {@link #SHOW_ALL} adds the rest and opens the list again, with what was picked before. */
    @Override
    public void setSelectedItem(Object item) {
        if (!SHOW_ALL.equals(item)) {
            super.setSelectedItem(item);
            return;
        }
        showAll = true;
        look(port());
        // The click that picked it still closes the list.
        SwingUtilities.invokeLater(() -> {
            if (isShowing()) {
                showPopup();
            }
        });
    }

    @Override
    public void doLayout() {
        layingOut = true;
        super.doLayout();
        layingOut = false;
    }

    /** The opened list gets as wide as this says, and the names need more room than the box has. */
    @Override
    public Dimension getSize() {
        Dimension size = super.getSize();
        if (!layingOut && isShowing()) {
            int names = 0;
            for (int i = 0; i < getItemCount(); i++) {
                names = Math.max(names, getRenderer().getListCellRendererComponent(new JList<>(), getItemAt(i), i, false, false)
                        .getPreferredSize().width);
            }
            size.width = Math.max(size.width, names + 4);
        }
        return size;
    }
}
