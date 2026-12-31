package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.radio.FrequencyUnit;
import com.pactorratt.alpha.radio.GridSquare;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * All settings, on pages. Save keeps what is on every one of them, and Cancel drops it. What the user edits in a window of
 * its own, such as the CQ, is saved there.
 *
 * <p><b>Adding a setting:</b> give it a row on the page it belongs to and beside what it goes with, wherever that is, and
 * mark it with {@link Form.Row#isNew}. Its page is marked by itself. With each release the user decides whether older marks
 * are taken away. A page is for:
 * <ul>
 * <li><b>Modem</b>: which one, how it is reached, and its own options. These come from its {@link ModemType}.
 * <li><b>Station</b>: who and where the user is, and what tells others about it.
 * <li><b>Connecting</b>: what happens by itself when the program or a link starts or ends.
 * <li><b>Chat</b>: typing, sending, and what the transcript shows.
 * <li><b>Canned text</b>: texts that a button sends.
 * <li><b>Appearance</b>: sizes, colors and units.
 * </ul>
 */
public final class SettingsDialog extends JDialog {

    public enum Page {
        MODEM("Modem"), STATION("Station"), CONNECTING("Connecting"), CHAT("Chat"), CANNED_TEXT("Canned text"),
        APPEARANCE("Appearance");

        private final String title;

        Page(String title) {
            this.title = title;
        }

        String title() {
            return title;
        }
    }

    private final AppController app;
    private final AppConfig config;
    private final JTabbedPane pages = new JTabbedPane();
    private final ModemPage modem;
    private final CallsignFields callsigns;
    private final JCheckBox reports;
    private final JTextField gridSquare;
    /** Only there for a modem that hears stations call each other. */
    private JComponent otherStations;
    /** Puts each setting into the config. */
    private final List<Runnable> stores = new ArrayList<>();
    private boolean saved;

    /** @param first the page to open with */
    public SettingsDialog(Window owner, AppController app, Page first) {
        super(owner, "Settings", ModalityType.APPLICATION_MODAL);
        this.app = app;
        config = app.config();
        modem = new ModemPage(app, this);
        callsigns = new CallsignFields(config, app.callsignModems());
        reports = Form.check("Show me on the list of stations on the air", config.isOnAirReports());
        gridSquare = new JTextField(config.getGridSquare(), 7);

        addPage(Page.MODEM, modem, false);
        addPage(Page.STATION, station());
        addPage(Page.CONNECTING, connecting());
        addPage(Page.CHAT, chat());
        addPage(Page.CANNED_TEXT, cannedText());
        addPage(Page.APPEARANCE, appearance());
        modemPicked();
        pages.setSelectedIndex(first.ordinal());
        pages.addChangeListener(e -> suitCallsigns());

        JPanel middle = new JPanel(new BorderLayout());
        middle.setBorder(BorderFactory.createEmptyBorder(Look.EDGE, Look.EDGE, 0, Look.EDGE));
        middle.add(pages);
        setLayout(new BorderLayout());
        add(middle, BorderLayout.CENTER);
        add(Look.buttons(this, null, Look.button("Save", this::save), Look.button("Cancel", this::dispose)), BorderLayout.SOUTH);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);
        Look.finish(this, owner);
    }

    /** Blocks until it is closed. @return whether the user has saved */
    public static boolean open(Window owner, AppController app, Page first) {
        SettingsDialog dialog = new SettingsDialog(owner, app, first);
        dialog.setVisible(true);
        return dialog.saved;
    }

    private void addPage(Page page, Form form) {
        JPanel content = new JPanel(new BorderLayout());
        content.add(form, BorderLayout.NORTH);
        addPage(page, content, form.hasNew());
    }

    private void addPage(Page page, JComponent content, boolean hasNew) {
        pages.addTab(page.title, content);
        // The white that Windows draws for a page.
        content.setOpaque(false);
        Look.seeThrough(content);
        JLabel name = new JLabel(page.title);
        name.setBorder(BorderFactory.createEmptyBorder(1, 6, 1, 6));
        if (hasNew) {
            Look.keepBackground(name, UiColors.NEW_SETTING);
        }
        pages.setTabComponentAt(pages.getTabCount() - 1, name);
    }

    // ---- the pages

    private Form station() {
        Form form = new Form();
        form.row(CallsignFields.CALLSIGN, "For what isn't Pactor, such as packet. Not every modem has it.", callsigns.callsign)
                .isNew("0.0.123");
        form.row(CallsignFields.PACTOR_CALLSIGN, callsigns.pactor.getToolTipText(), callsigns.pactor);
        stores.add(() -> callsigns.save(config));
        form.gap();
        form.row("On-air reports", "<html>Every 5 minutes and after a change, sends your callsign, grid square, frequency, "
                + "modem type and what you are doing,<br>with the callsign of the station you call or are linked with, to a "
                + "public list.<br>Adds a box to the main window for a status text of your own. Assumes that the radio is on "
                + "USB.</html>", reports);
        form.row("Grid square", "Such as DN22rn. With only DN22, mm is added for the middle of the square. Needed for on-air "
                + "reports.", gridSquare);
        gridSquare.setEnabled(reports.isSelected());
        reports.addActionListener(e -> {
            gridSquare.setEnabled(reports.isSelected());
            if (reports.isSelected()) {
                gridSquare.requestFocusInWindow();
            }
        });
        gridSquare.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                gridSquare.setText(tidyGridSquare());
            }
        });
        stores.add(() -> {
            config.setOnAirReports(reports.isSelected());
            config.setGridSquare(tidyGridSquare());
        });
        form.gap();
        JComboBox<LoggingProgram> logging = Look.fix(new JComboBox<>(LoggingProgram.values()), 130);
        logging.setSelectedItem(config.getLoggingProgram());
        stores.add(() -> config.setLoggingProgram((LoggingProgram) logging.getSelectedItem()));
        form.row("Logging program", "Where Log QSO on the FEC and ARQ windows sends a contact. None turns Log QSO off.", logging);
        return form;
    }

    private Form connecting() {
        Form form = new Form();
        String start = "When PactorRATT starts";
        form.row(start, "Runs Modem → Connect once the main window is open.",
                check("Connect to the modem", config.isAutoConnectTnc(), config::setAutoConnectTnc));
        form.row(start, "Opens the FEC window once the modem is connected, so that you see who is on the air.",
                check("Open the FEC window once connected", config.isListenOnStart(), config::setListenOnStart));
        form.gap();
        String link = "When a link starts";
        form.row(link, "Closes the FEC window and turns Listen off when an ARQ link starts.",
                check("Close the FEC window", config.isCloseFecOnArqLink(), config::setCloseFecOnArqLink));
        form.row(link, "Closes any earlier ARQ window when an ARQ link starts.",
                check("Close older ARQ windows", config.isOnlyOneArqWindow(), config::setOnlyOneArqWindow));
        return form;
    }

    private Form chat() {
        Form form = new Form();
        JRadioButton[] enter = enterKey(config.getCommitMode());
        String enterTip = "What Enter does while you type in the ARQ window. In the FEC window, it always starts a new line.";
        form.row("Enter key", enterTip, enter[0]);
        form.row("Enter key", enterTip, enter[1]);
        stores.add(() -> config.setCommitMode(enterKey(enter)));
        form.row("Changeover, disconnect", "<html>Before a changeover or disconnect that waits until all is sent, or has canned "
                + "text,<br>what is still in Compose is sent first.</html>",
                check("Send what is still in Compose first", config.isSendAllOnCho(), config::setSendAllOnCho));
        form.gap();
        List<Integer> stamps = List.of(AppConfig.TIMESTAMP_OFF, AppConfig.TIMESTAMP_HM, AppConfig.TIMESTAMP_DATE);
        JRadioButton[] stamp = Form.choice(Math.max(0, stamps.indexOf(config.getTranscriptTimestamp())),
                "Off", "Time", "Date and time");
        form.row("Time on each line", "In the transcript. Time looks like [15:04], and date and time like [06-11-26 15:04].", stamp);
        stores.add(() -> config.setTranscriptTimestamp(stamps.get(picked(stamp))));
        otherStations = form.row("Other stations", "Leaves out the lines that show one station calling another. Lines already on "
                + "screen stay, and Being called on the main window still updates.",
                check("Hide their calls to each other", config.isSuppressConnectFrames(), config::setSuppressConnectFrames));
        return form;
    }

    private Form cannedText() {
        Form form = new Form();
        form.wide("Changeover", "Sent by Canned changeover, before the other station gets its turn.",
                text(config.getCannedHandoverText(), config::setCannedHandoverText));
        form.wide("Disconnect", "Sent by Canned disconnect, before the link ends.",
                text(config.getCannedDisconnectText(), config::setCannedDisconnectText));
        JTextArea away = Form.area(config.getAwayMsg(), 3);
        stores.add(() -> config.setAwayMsg(away.getText()));
        form.lines("Away message", "Waits to be sent in the next new ARQ window while Away is ticked in the FEC window.", away);
        form.gap();
        JTextArea cq = Form.area(config.cqFecPayload(), 3);
        cq.setEditable(false);
        cq.setBackground(UIManager.getColor("TextField.inactiveBackground"));
        form.lines("CQ", "What the CQ button sends.", cq);
        JButton edit = Look.button("Edit CQ…", () -> {
            CqDialog.open(this, app);
            cq.setText(config.cqFecPayload());
            cq.setCaretPosition(0);
        });
        form.row("", "Opens the same window as a right-click on the CQ button.", edit);
        return form;
    }

    private Form appearance() {
        Form form = new Form();
        int sizeBefore = config.getTextSize();
        JSpinner size = Form.number(sizeBefore, AppConfig.MIN_TEXT_SIZE, AppConfig.MAX_TEXT_SIZE);
        // Shows at once in the open windows.
        size.addChangeListener(e -> {
            config.setTextSize((Integer) size.getValue());
            app.applyChatFont();
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (!saved) {
                    config.setTextSize(sizeBefore);
                    app.applyChatFont();
                }
            }
        });
        form.row("Text size", "For the transcript, Compose and the text waiting to be sent.", size);
        ColorButton sent = new ColorButton(config.getOutgoingText());
        ColorButton received = new ColorButton(config.getIncomingText());
        form.row("Sent text", "Color of what you send, in the transcript.", sent);
        form.row("Received text", "Color of what you receive, in the transcript.", received);
        stores.add(() -> {
            config.setOutgoingText(sent.getForeground());
            config.setIncomingText(received.getForeground());
        });
        form.gap();
        JSpinner nameWidth = Form.number(config.getBuddyNameWidth(), AppConfig.MIN_BUDDY_NAME_WIDTH, Buddy.NAME_MAX);
        stores.add(() -> config.setBuddyNameWidth((Integer) nameWidth.getValue()));
        form.row("Buddy name width", "How much of a buddy's name the main window shows. The note gets the rest of the line.",
                nameWidth, new JLabel("characters")).isNew("0.0.122");
        JRadioButton[] unit = Form.choice(config.getFrequencyUnit() == FrequencyUnit.KHZ ? 0 : 1, "kHz", "MHz");
        form.row("Show frequency in", "How the main window's frequency is typed and shown: 14068.5 kHz or 14.0685 MHz.", unit);
        stores.add(() -> config.setFrequencyUnit(unit[0].isSelected() ? FrequencyUnit.KHZ : FrequencyUnit.MHZ));
        return form;
    }

    /** The buttons that pick what Enter does. */
    static JRadioButton[] enterKey(CommitMode now) {
        return Form.choice(now == CommitMode.MESSAGE ? 1 : 0, "Sends the line", "Starts a new line, and Send sends all of it");
    }

    static CommitMode enterKey(JRadioButton[] buttons) {
        return buttons[1].isSelected() ? CommitMode.MESSAGE : CommitMode.LINE;
    }

    private JCheckBox check(String label, boolean on, Consumer<Boolean> store) {
        JCheckBox box = Form.check(label, on);
        stores.add(() -> store.accept(box.isSelected()));
        return box;
    }

    private JTextField text(String text, Consumer<String> store) {
        JTextField field = new JTextField(text, 20);
        stores.add(() -> store.accept(field.getText()));
        return field;
    }

    private static int picked(JRadioButton[] choice) {
        for (int i = 0; i < choice.length; i++) {
            if (choice[i].isSelected()) {
                return i;
            }
        }
        return 0;
    }

    /** Nothing to tidy in one that isn't a grid square. */
    private String tidyGridSquare() {
        String tidy = GridSquare.tidy(gridSquare.getText());
        return tidy == null ? gridSquare.getText() : tidy;
    }

    // ---- what depends on the modem

    /** Shows what the picked modem has. */
    void modemPicked() {
        ModemType type = modem.picked();
        otherStations.setVisible(type == app.modemType() ? app.hasFeature(Feature.CONNECT_FRAMES)
                : type.features().contains(Feature.CONNECT_FRAMES));
        suitCallsigns();
        if (isDisplayable()) {
            pack();
        }
    }

    /** The callsigns have to suit the modem on the first page, whether it is saved or not. */
    private void suitCallsigns() {
        callsigns.suit(app.callsignModems(modem.picked(), modem.typed()));
    }

    // ---- saving

    private void save() {
        suitCallsigns();
        if (callsigns.wrong() != null) {
            refuse(callsigns.wrong(), "Callsign", callsigns.problem());
            return;
        }
        if (reports.isSelected() && GridSquare.tidy(gridSquare.getText()) == null) {
            refuse(gridSquare, "Grid square", GridSquare.problem(gridSquare.getText()));
            return;
        }
        boolean reconnects = modem.reconnects();
        if (reconnects && !app.mayEndLink(this, "This change disconnects the modem, which")) {
            return;
        }
        String modemBefore = config.getModem();
        Color sentBefore = config.getOutgoingText();
        Color receivedBefore = config.getIncomingText();
        modem.store();
        stores.forEach(Runnable::run);
        saved = true;
        dispose();
        app.settingsChanged(modemBefore, reconnects, sentBefore, receivedBefore);
    }

    /** Nothing is saved, and the window stays open to put it right. Both fields that can be wrong are on one page. */
    private void refuse(JTextField field, String title, String why) {
        pages.setSelectedIndex(Page.STATION.ordinal());
        Popups.warn(this, title, why);
        field.requestFocusInWindow();
        field.selectAll();
    }

    /** Shows its color on any background, and picks another when pressed. */
    private static final class ColorButton extends JButton {

        ColorButton(Color color) {
            setForeground(color);
            setBorder(null);
            setContentAreaFilled(false);
            setPreferredSize(new Dimension(36, 20));
            addActionListener(e -> {
                Color picked = pick();
                if (picked != null) {
                    setForeground(picked);
                }
            });
        }

        /** Null when the user cancelled. */
        private Color pick() {
            JColorChooser chooser = new JColorChooser(getForeground());
            JLabel demo = new JLabel("RR 73 OM SK");
            demo.setOpaque(true);
            demo.setBackground(UiColors.TRANSCRIPT_BG);
            demo.setForeground(getForeground());
            demo.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 16));
            demo.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
            chooser.getSelectionModel().addChangeListener(e -> demo.setForeground(chooser.getColor()));
            chooser.setPreviewPanel(demo);
            Color[] picked = {null};
            JColorChooser.createDialog(this, "Text color", true, chooser, e -> picked[0] = chooser.getColor(), null)
                    .setVisible(true);
            return picked[0];
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(getForeground());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Color.DARK_GRAY);
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
        }
    }
}
