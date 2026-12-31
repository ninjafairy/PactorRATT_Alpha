package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.SavedFrequency;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;
import com.pactorratt.alpha.radio.HamBand;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.JToolTip;
import javax.swing.KeyStroke;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The dial frequency under the Call button: large text that becomes a box when clicked, the band,
 * and a menu of favorites.
 *
 * <p>Only Enter accepts a typed number. Esc, a click anywhere else, or switching windows discards it.
 * The wheel changes the digit under the pointer. Nothing here depends on the modem, so nothing here is
 * ever disabled with it.
 */
final class FrequencyRow extends JPanel {

    private static final float TEXT_SIZE = 20f;
    private static final String READOUT_CARD = "readout";
    private static final String BOX_CARD = "box";

    private final AppController app;
    private final CardLayout cards = new CardLayout();
    private final JPanel value = new JPanel(cards) {
        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }
    };
    private final EntryBox box = new EntryBox();
    private final JLabel boxUnit = new JLabel();
    private final Readout readout = new Readout();
    private final JLabel bandLabel = new JLabel();
    private final JButton favoritesButton = new JButton(new DownArrow());

    private boolean editing;
    /** Windows already on screen, so one PactorRATT opens by itself isn't taken for the operator switching. */
    private final Set<Window> knownWindows = new HashSet<>();
    private final AWTEventListener pressElsewhere = this::cancelOnPressElsewhere;
    private Popup problemTip;

    FrequencyRow(AppController app) {
        this.app = app;
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        setAlignmentX(Component.LEFT_ALIGNMENT);

        Font font = bandLabel.getFont().deriveFont(Font.BOLD, TEXT_SIZE);
        box.setFont(font);
        boxUnit.setFont(font);
        boxUnit.setForeground(Color.BLACK);
        readout.setFont(font);

        JPanel entry = new JPanel(new BorderLayout(6, 0));
        entry.setOpaque(false);
        entry.add(box, BorderLayout.CENTER);
        entry.add(boxUnit, BorderLayout.EAST);
        value.setOpaque(false);
        value.add(readout, READOUT_CARD);
        value.add(entry, BOX_CARD);

        bandLabel.setFont(bandLabel.getFont().deriveFont(Font.BOLD));
        favoritesButton.setMargin(new Insets(2, 4, 2, 4));
        favoritesButton.setPreferredSize(new Dimension(22, 18));
        Look.fix(favoritesButton);
        favoritesButton.setToolTipText("Favorite frequencies");
        favoritesButton.getAccessibleContext().setAccessibleName("Favorite frequencies");
        favoritesButton.addActionListener(e -> showFavorites());

        add(value);
        add(Box.createHorizontalStrut(8));
        add(bandLabel);
        add(Box.createHorizontalStrut(8));
        add(favoritesButton);
        add(Box.createHorizontalGlue());

        box.addActionListener(e -> acceptTyped());
        box.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "cancelFrequency");
        box.getActionMap().put("cancelFrequency", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                closeBox(true);
            }
        });
        box.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                cancelOnFocusLost(e);
            }
        });
        refresh();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    /** The digits line up with the rows above and below, and not the frame that is around them while one is typed. */
    @Override
    public void setBounds(int x, int y, int width, int height) {
        int frame = box.getInsets().left;
        super.setBounds(x - frame, y, width + frame, height);
    }

    /** Shows the current frequency and unit. An open box keeps what is being typed. EDT. */
    void refresh() {
        Frequency frequency = app.frequency();
        FrequencyUnit unit = unit();
        boxUnit.setText(unit.suffix());
        HamBand band = frequency == null ? null : HamBand.of(frequency);
        bandLabel.setText(frequency == null ? "" : band == null ? "—" : band.label());
        bandLabel.setToolTipText(frequency != null && band == null ? "Outside the ham bands" : null);
        readout.getAccessibleContext().setAccessibleName(
                frequency == null ? "Frequency, not set" : "Frequency " + frequency.label(unit));
        readout.revalidate();
        readout.repaint();
    }

    private FrequencyUnit unit() {
        return app.config().getFrequencyUnit();
    }

    private void openBox() {
        if (editing) {
            return;
        }
        editing = true;
        knownWindows.clear();
        for (Window window : Window.getWindows()) {
            if (window.isShowing()) {
                knownWindows.add(window);
            }
        }
        Frequency frequency = app.frequency();
        box.setText(frequency == null ? "" : frequency.digits(unit()));
        clearProblem();
        cards.show(value, BOX_CARD);
        box.selectAll();
        box.requestFocusInWindow();
        Toolkit.getDefaultToolkit().addAWTEventListener(pressElsewhere, AWTEvent.MOUSE_EVENT_MASK);
    }

    /**
     * Back to plain text, dropping whatever was typed.
     *
     * @param keepFocus put the focus on the readout. Left alone, Swing would pass it to some other
     *                  control, where a second Enter could press a button such as Call.
     */
    private void closeBox(boolean keepFocus) {
        if (!editing) {
            return;
        }
        editing = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(pressElsewhere);
        clearProblem();
        cards.show(value, READOUT_CARD);
        if (keepFocus) {
            readout.requestFocusInWindow();
        }
    }

    private void acceptTyped() {
        Frequency typed = Frequency.parse(box.getText(), unit());
        if (typed == null) {
            showProblem(Frequency.problem(box.getText(), unit()));
            return;
        }
        closeBox(true);
        app.setFrequency(typed);
    }

    /** Swing leaves the focus alone when a label or panel is clicked, so clicks are watched directly. */
    private void cancelOnPressElsewhere(AWTEvent event) {
        if (event.getID() == MouseEvent.MOUSE_PRESSED && event.getSource() != box) {
            // A control that wants the focus takes it after this, as the press reaches it.
            closeBox(true);
        }
    }

    private void cancelOnFocusLost(FocusEvent event) {
        if (!editing) {
            return;
        }
        Component opposite = event.getOppositeComponent();
        Window own = SwingUtilities.getWindowAncestor(this);
        Window to = opposite instanceof Window window ? window
                : opposite == null ? null : SwingUtilities.getWindowAncestor(opposite);
        if (to != null && knownWindows.add(to)) {
            // PactorRATT opened this window, such as FEC once the modem connects. Typing can go on after.
            return;
        }
        closeBox(to != own);
    }

    private void showProblem(String text) {
        clearProblem();
        box.setProblem(true);
        JToolTip tip = box.createToolTip();
        tip.setTipText(text);
        Point at = box.getLocationOnScreen();
        int y = at.y + box.getHeight() + 2;
        Rectangle screen = box.getGraphicsConfiguration().getBounds();
        int height = tip.getPreferredSize().height;
        if (y + height > screen.y + screen.height) {
            y = at.y - height - 2;
        }
        problemTip = PopupFactory.getSharedInstance().getPopup(box, tip, at.x, y);
        problemTip.show();
    }

    private void clearProblem() {
        box.setProblem(false);
        if (problemTip != null) {
            problemTip.hide();
            problemTip = null;
        }
    }

    private void showFavorites() {
        JPopupMenu menu = new JPopupMenu();
        List<SavedFrequency> favorites;
        try {
            favorites = app.savedFrequencies();
        } catch (IOException e) {
            favorites = List.of();
            JMenuItem failed = new JMenuItem("(failed to read frequencies.txt)");
            failed.setEnabled(false);
            menu.add(failed);
        }
        JMenu remove = new JMenu("Remove");
        for (SavedFrequency favorite : favorites) {
            JMenuItem pick = new JMenuItem(favorite.label(unit()));
            pick.addActionListener(e -> app.setFrequency(favorite.frequency()));
            menu.add(pick);
            JMenuItem drop = new JMenuItem(favorite.label(unit()));
            drop.addActionListener(e -> warn(app.removeFavoriteFrequency(favorite.frequency())));
            remove.add(drop);
        }
        remove.setEnabled(!favorites.isEmpty());
        if (menu.getComponentCount() > 0) {
            menu.addSeparator();
        }
        Frequency current = app.frequency();
        JMenuItem add = new JMenuItem("Add current frequency…");
        add.setEnabled(current != null);
        String savedName = favorites.stream()
                .filter(favorite -> favorite.frequency().equals(current))
                .map(SavedFrequency::name)
                .findFirst().orElse("");
        add.addActionListener(e -> addFavorite(current, savedName));
        menu.add(add);
        menu.add(remove);
        menu.show(favoritesButton, 0, favoritesButton.getHeight());
    }

    private void addFavorite(Frequency frequency, String savedName) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this), "Add favorite frequency",
                Dialog.ModalityType.APPLICATION_MODAL);
        JTextField name = new JTextField(savedName, 24);
        Form form = new Form(76);
        form.row("Frequency", null, new JLabel(frequency.label(unit())));
        form.wide("Name", "Shown beside the frequency. Can stay empty.", name);
        dialog.setLayout(new BorderLayout());
        dialog.add(form, BorderLayout.CENTER);
        dialog.add(Look.buttons(dialog, null, Look.button("Save", () -> {
            if (!warn(app.saveFavoriteFrequency(frequency, name.getText()))) {
                dialog.dispose();
            }
        }), Look.button("Cancel", dialog::dispose)), BorderLayout.SOUTH);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setResizable(false);
        Look.finish(dialog, SwingUtilities.getWindowAncestor(this));
        dialog.setVisible(true);
    }

    /** Shows {@code warning} unless it is null. True when there was one. */
    private boolean warn(String warning) {
        if (warning == null) {
            return false;
        }
        Popups.warn(this, "Favorite frequencies", warning);
        return true;
    }

    /** The text box. A refused number gets a red outline until the text changes. */
    private final class EntryBox extends JTextField {
        private boolean problem;

        EntryBox() {
            getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    clearProblem();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    clearProblem();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                }
            });
        }

        void setProblem(boolean problem) {
            this.problem = problem;
            repaint();
        }

        /** A steady width, whatever is typed. */
        @Override
        public Dimension getPreferredSize() {
            return sizeFor("00000.0000");
        }

        @Override
        public Dimension getMinimumSize() {
            return sizeFor("00000.0");
        }

        private Dimension sizeFor(String digits) {
            Insets insets = getInsets();
            return new Dimension(getFontMetrics(getFont()).stringWidth(digits) + insets.left + insets.right,
                    super.getPreferredSize().height);
        }

        @Override
        protected void paintBorder(Graphics g) {
            super.paintBorder(g);
            if (problem) {
                g.setColor(Color.RED);
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                g.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
            }
        }
    }

    /**
     * The frequency as plain text. With the pointer over it, the dropped zeros show in gray so the
     * wheel can reach every digit down to 1 Hz.
     */
    private final class Readout extends JPanel {
        private static final Color HIDDEN_DIGIT = new Color(0x93, 0x8E, 0x84);
        private static final Color DIGIT_BG = new Color(0xF4, 0xF1, 0xE8);
        /** The hand moves a little as the wheel turns. This much, in pixels, isn't aiming elsewhere. */
        private static final int WHEEL_WOBBLE = 4;

        private boolean hovered;
        /** The digit the wheel changes, as {@link Frequency#placeAt} gives it, or null. */
        private Integer place;
        /** Pointer position at the last wheel turn, while it still counts as the same place. */
        private Point wheelPoint;
        private boolean focusShown;

        Readout() {
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
            setToolTipText("Click to type a frequency. Turn the wheel over a digit to change it.");
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        leave();
                        openBox();
                    }
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    aimAt(e.getPoint());
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    aimAt(e.getPoint());
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    leave();
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    turnWheel(e);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    // Only for Tab. After Enter or a click this stays plain text.
                    focusShown = e.getCause() == FocusEvent.Cause.TRAVERSAL_FORWARD
                            || e.getCause() == FocusEvent.Cause.TRAVERSAL_BACKWARD;
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    focusShown = false;
                    repaint();
                }
            });
            // Not Enter: pressing it twice would open the box again.
            getInputMap().put(KeyStroke.getKeyStroke("SPACE"), "typeFrequency");
            getInputMap().put(KeyStroke.getKeyStroke("F2"), "typeFrequency");
            getActionMap().put("typeFrequency", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    openBox();
                }
            });
        }

        private void aimAt(Point point) {
            hovered = true;
            // Stepping 9999 to 10000 moves every digit over. Keep the one being turned until the
            // pointer really moves, or the next click of the wheel would change its neighbor.
            if (wheelPoint == null || wheelPoint.distance(point) > WHEEL_WOBBLE) {
                wheelPoint = null;
                place = placeUnder(point.x);
            }
            repaint();
        }

        private void leave() {
            hovered = false;
            place = null;
            wheelPoint = null;
            repaint();
        }

        private void turnWheel(MouseWheelEvent e) {
            aimAt(e.getPoint());
            Frequency frequency = app.frequency();
            int clicks = e.getWheelRotation();
            if (frequency == null || place == null || clicks == 0) {
                return;
            }
            wheelPoint = e.getPoint();
            app.setFrequency(frequency.stepped(place, -clicks));
        }

        private Integer placeUnder(int x) {
            Frequency frequency = app.frequency();
            if (frequency == null || x < left()) {
                return null;
            }
            String all = frequency.allDigits(unit());
            FontMetrics fm = getFontMetrics(getFont());
            for (int i = 0; i < all.length(); i++) {
                if (x < left() + fm.stringWidth(all.substring(0, i + 1))) {
                    return frequency.placeAt(i, unit());
                }
            }
            return null;
        }

        /** Lines the digits up with the ones in the box, so they don't jump when it opens. */
        private int left() {
            return box.getInsets().left;
        }

        private String unset() {
            return unit() == FrequencyUnit.KHZ ? "-----" : "--.---";
        }

        private Dimension sizeFor(String digits) {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(left() + fm.stringWidth(digits + " " + unit().suffix()) + 2, fm.getHeight() + 4);
        }

        /** Room for every digit, so the band and menu stay put when the pointer brings the zeros back. */
        @Override
        public Dimension getPreferredSize() {
            Frequency frequency = app.frequency();
            return sizeFor(frequency == null ? unset() : frequency.allDigits(unit()));
        }

        @Override
        public Dimension getMinimumSize() {
            Frequency frequency = app.frequency();
            return sizeFor(frequency == null ? unset() : frequency.digits(unit()));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            if (Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints") instanceof Map<?, ?> hints) {
                g2.addRenderingHints(hints);
            }
            FontMetrics fm = g2.getFontMetrics(getFont());
            int top = (getHeight() - fm.getHeight()) / 2;
            int base = top + fm.getAscent();
            Frequency frequency = app.frequency();
            String solid = frequency == null ? unset() : frequency.digits(unit());
            String all = frequency == null || !hovered ? solid : frequency.allDigits(unit());

            int turning = frequency == null || place == null ? -1 : frequency.indexOfPlace(place, unit());
            if (turning >= 0) {
                int x = left() + fm.stringWidth(all.substring(0, turning));
                int width = fm.charWidth(all.charAt(turning));
                g2.setColor(DIGIT_BG);
                g2.fillRect(x, top, width, fm.getHeight());
                g2.setColor(Color.BLACK);
                g2.fillRect(x, top + fm.getHeight() - 1, width, 2);
            }
            g2.setColor(HIDDEN_DIGIT);
            g2.drawString(all.substring(solid.length()), left() + fm.stringWidth(solid), base);
            g2.setColor(Color.BLACK);
            g2.drawString(solid, left(), base);
            // In the narrowest window the zeros leave no room for the unit. Drop it rather than cut it.
            if (!hovered || sizeFor(all).width <= getWidth()) {
                g2.drawString(" " + unit().suffix(), left() + fm.stringWidth(all), base);
            }
            if (focusShown) {
                g2.setColor(Color.DARK_GRAY);
                g2.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
            g2.dispose();
        }
    }

    /** Drawn, because not every Windows font has the character. */
    private static final class DownArrow implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            g.setColor(Color.BLACK);
            for (int row = 0; row < getIconHeight(); row++) {
                g.fillRect(x + row, y + row, getIconWidth() - 2 * row, 1);
            }
        }

        @Override
        public int getIconWidth() {
            return 9;
        }

        @Override
        public int getIconHeight() {
            return 5;
        }
    }
}
