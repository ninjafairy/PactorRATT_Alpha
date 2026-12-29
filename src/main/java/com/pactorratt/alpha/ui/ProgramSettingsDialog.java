package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.onair.OnAirReport;
import com.pactorratt.alpha.radio.FrequencyUnit;
import com.pactorratt.alpha.radio.GridSquare;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ChangeListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Locale;

public final class ProgramSettingsDialog extends JDialog {

    private final JTextArea cannedCqArea;
    private final JTextArea cqFooterArea;
    private final JSpinner cqRepeatSpinner;

    public ProgramSettingsDialog(Window owner, AppController app) {
        super(owner, "Settings — Program", ModalityType.APPLICATION_MODAL);
        AppConfig config = app.config();

        JTextField callsign = new JTextField(config.getCallsign(), 12);
        JRadioButton line = new JRadioButton("Line (Enter commits line)", config.getCommitMode() == CommitMode.LINE);
        JRadioButton message = new JRadioButton("Message (Send commits compose)", config.getCommitMode() == CommitMode.MESSAGE);
        ButtonGroup commitGroup = new ButtonGroup();
        commitGroup.add(line);
        commitGroup.add(message);

        JCheckBox listenOnStart = new JCheckBox("Listen on start", config.isListenOnStart());
        listenOnStart.setToolTipText("After the TNC connects, open FEC/Monitor once this launch.");
        JCheckBox autoConnectTnc = new JCheckBox("Autoconnect", config.isAutoConnectTnc());
        autoConnectTnc.setToolTipText("On startup, run TNC → Connect after the main window opens.");
        JCheckBox onlyOneArqWindow = new JCheckBox("Only 1 ARQ window", config.isOnlyOneArqWindow());
        onlyOneArqWindow.setToolTipText("When a new ARQ link opens, close any previous ARQ window.");
        JCheckBox closeFecOnArqLink = new JCheckBox("Close FEC on ARQ", config.isCloseFecOnArqLink());
        closeFecOnArqLink.setToolTipText(
                "When an ARQ link opens, close the FEC window and turn Listen off.");
        JCheckBox suppressConnect = new JCheckBox("Suppress connect frames", config.isSuppressConnectFrames());
        suppressConnect.setToolTipText(
                "Leave out the lines that show one station calling another. Lines already on screen stay. "
                        + "The Connect list still updates.");
        suppressConnect.setVisible(app.hasFeature(Feature.CONNECT_FRAMES));
        int stampMode = config.getTranscriptTimestamp();
        JRadioButton stampOff = new JRadioButton("Off", stampMode == AppConfig.TIMESTAMP_OFF);
        JRadioButton stampHm = new JRadioButton("Hour and minute", stampMode == AppConfig.TIMESTAMP_HM);
        JRadioButton stampDate = new JRadioButton("Date and time", stampMode == AppConfig.TIMESTAMP_DATE);
        stampOff.setToolTipText("No timestamp on transcript lines.");
        stampHm.setToolTipText("Start each new transcript line with [HH:mm]. Example: [15:04] ");
        stampDate.setToolTipText(
                "Start each new transcript line with [DD-MM-YY HH:mm]. Example: [06-11-26 15:04] ");
        ButtonGroup stampGroup = new ButtonGroup();
        stampGroup.add(stampOff);
        stampGroup.add(stampHm);
        stampGroup.add(stampDate);
        JRadioButton unitKhz = new JRadioButton("kHz", config.getFrequencyUnit() == FrequencyUnit.KHZ);
        JRadioButton unitMhz = new JRadioButton("MHz", config.getFrequencyUnit() == FrequencyUnit.MHZ);
        unitKhz.setToolTipText("Type and show the main window's frequency in kHz. Example: 14068.5");
        unitMhz.setToolTipText("Type and show the main window's frequency in MHz. Example: 14.0685");
        ButtonGroup unitGroup = new ButtonGroup();
        unitGroup.add(unitKhz);
        unitGroup.add(unitMhz);
        JCheckBox onAirReports = new JCheckBox("Enable on-air reports", config.isOnAirReports());
        onAirReports.setToolTipText("<html>Every 5 minutes and after a change, sends your callsign, grid square, "
                + "frequency, modem type and what you are doing,<br>with the callsign of the station you call or are linked with, "
                + "to a public list.<br>Adds a box to the main window for a status text of your own. Assumes that the radio is on USB.</html>");
        JTextField gridSquare = new JTextField(config.getGridSquare(), 7);
        gridSquare.setToolTipText("Such as DN22rn. With only DN22, mm is added for the middle of the square.");
        gridSquare.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                String tidy = GridSquare.tidy(gridSquare.getText());
                if (tidy != null) {
                    gridSquare.setText(tidy);
                }
            }
        });
        JPanel gridSquareRow = compactLabeled("Grid square", gridSquare);
        gridSquareRow.setVisible(onAirReports.isSelected());
        onAirReports.addActionListener(e -> {
            gridSquareRow.setVisible(onAirReports.isSelected());
            if (onAirReports.isSelected()) {
                gridSquare.requestFocusInWindow();
            }
        });
        JComboBox<LoggingProgram> loggingProgram = new JComboBox<>(LoggingProgram.values());
        loggingProgram.setSelectedItem(config.getLoggingProgram());
        loggingProgram.setPreferredSize(new Dimension(130, loggingProgram.getPreferredSize().height));
        loggingProgram.setToolTipText(
                "Where Log QSO on the FEC and ARQ windows sends a contact. None turns Log QSO off.");
        JCheckBox sendAllOnCho = new JCheckBox("Send all on CHO", config.isSendAllOnCho());
        sendAllOnCho.setToolTipText(
                "Before CHO after traffic, Canned CHO, Disc. when finished, or Canned text disc., "
                        + "send Compose first.");
        JTextField handover = new JTextField(config.getCannedHandoverText(), 20);
        JTextField disconnect = new JTextField(config.getCannedDisconnectText(), 20);
        cannedCqArea = multiline(config.getCannedCqText(),
                "Repeated as a block. A blank block sends CQ Footer once.");
        cqFooterArea = multiline(config.getCannedCqFooter(),
                "Sent once after the repeated CQ block.");
        JTextArea awayMsg = multiline(config.getAwayMsg(),
                "Loaded into a new ARQ window's TX buffer when the FEC Away box is checked.");

        cqRepeatSpinner = new JSpinner(new SpinnerNumberModel(config.getCqRepeat(), 1, 10, 1));
        narrowSpinner(cqRepeatSpinner);
        cqRepeatSpinner.setToolTipText("How many copies of the canned CQ block to send. 1–10.");
        JPanel cqRepeatRow = compactLabeled("Repeat", cqRepeatSpinner);

        Color originalOutgoing = config.getOutgoingText();
        Color originalIncoming = config.getIncomingText();
        int originalTextSize = config.getTextSize();
        ColorSwatch outgoingSwatch = new ColorSwatch(originalOutgoing);
        ColorSwatch incomingSwatch = new ColorSwatch(originalIncoming);
        outgoingSwatch.addActionListener(e -> {
            Color picked = chooseColor(outgoingSwatch.color());
            if (picked != null) {
                outgoingSwatch.setColor(picked);
            }
        });
        incomingSwatch.addActionListener(e -> {
            Color picked = chooseColor(incomingSwatch.color());
            if (picked != null) {
                incomingSwatch.setColor(picked);
            }
        });
        JSpinner textSize = new JSpinner(new SpinnerNumberModel(
                originalTextSize, AppConfig.MIN_TEXT_SIZE, AppConfig.MAX_TEXT_SIZE, 1));
        narrowSpinner(textSize);
        textSize.setToolTipText("Monospaced size for the transcript, compose, and App TX buffer.");
        textSize.addChangeListener(e -> {
            config.setTextSize((Integer) textSize.getValue());
            app.applyChatFont();
        });

        JSpinner buddyNameWidth = new JSpinner(new SpinnerNumberModel(
                config.getBuddyNameWidth(), AppConfig.MIN_BUDDY_NAME_WIDTH, Buddy.NAME_MAX, 1));
        narrowSpinner(buddyNameWidth);
        buddyNameWidth.setToolTipText("How many characters of a buddy's name the main window shows. "
                + "The note gets the rest of the line.");

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(new EmptyBorder(10, 10, 10, 10));
        addRow(form, labeled("Local callsign", callsign));
        addRow(form, sideBySide(line, message));
        addRow(form, sideBySide(
                new JLabel("Text outgoing color"), outgoingSwatch,
                new JLabel("Text incoming color"), incomingSwatch));
        addRow(form, checkboxColumns(
                autoConnectTnc, listenOnStart,
                sendAllOnCho, suppressConnect,
                onlyOneArqWindow, closeFecOnArqLink));
        addRow(form, sideBySide(new JLabel("Transcript timestamps"), stampOff, stampHm, stampDate));
        addRow(form, sideBySide(new JLabel("Frequency in"), unitKhz, unitMhz));
        addRow(form, sideBySide(onAirReports, gridSquareRow));
        addRow(form, compactLabeled("Logging program", loggingProgram));
        addRow(form, sideBySide(
                compactLabeled("Text size", textSize), compactLabeled("Buddy name width", buddyNameWidth)));

        JPanel canned = section("Canned text");
        addRow(canned, labeled("Handover", handover));
        addRow(canned, labeled("Disconnect", disconnect));
        addRow(canned, labeled("Away", new JScrollPane(awayMsg)));
        addRow(form, canned);

        JPanel cq = section("CQ text");
        addRow(cq, labeled("CQ", new JScrollPane(cannedCqArea)));
        addRow(cq, cqRepeatRow);
        addRow(cq, labeled("Footer", new JScrollPane(cqFooterArea)));
        addRow(form, cq);

        boolean[] committed = {false};
        JButton save = new JButton("Save");
        save.addActionListener(e -> {
            String locator = GridSquare.tidy(gridSquare.getText());
            if (onAirReports.isSelected()) {
                if (!OnAirReport.isCallsign(callsign.getText().trim().toUpperCase(Locale.ROOT))) {
                    refuse(callsign, "On-air reports need your callsign.");
                    return;
                }
                if (locator == null) {
                    refuse(gridSquare, GridSquare.problem(gridSquare.getText()));
                    return;
                }
            }
            config.setOnAirReports(onAirReports.isSelected());
            config.setGridSquare(locator == null ? gridSquare.getText() : locator);
            config.setCallsign(callsign.getText());
            config.setCommitMode(line.isSelected() ? CommitMode.LINE : CommitMode.MESSAGE);
            config.setListenOnStart(listenOnStart.isSelected());
            config.setAutoConnectTnc(autoConnectTnc.isSelected());
            config.setOnlyOneArqWindow(onlyOneArqWindow.isSelected());
            config.setCloseFecOnArqLink(closeFecOnArqLink.isSelected());
            config.setSuppressConnectFrames(suppressConnect.isSelected());
            config.setTranscriptTimestamp(stampDate.isSelected()
                    ? AppConfig.TIMESTAMP_DATE
                    : stampHm.isSelected() ? AppConfig.TIMESTAMP_HM : AppConfig.TIMESTAMP_OFF);
            config.setFrequencyUnit(unitMhz.isSelected() ? FrequencyUnit.MHZ : FrequencyUnit.KHZ);
            config.setLoggingProgram((LoggingProgram) loggingProgram.getSelectedItem());
            config.setSendAllOnCho(sendAllOnCho.isSelected());
            config.setCannedHandoverText(handover.getText());
            config.setCannedDisconnectText(disconnect.getText());
            config.setCannedCqText(cannedCqArea.getText());
            config.setCannedCqFooter(cqFooterArea.getText());
            config.setAwayMsg(awayMsg.getText());
            config.setCqRepeat((Integer) cqRepeatSpinner.getValue());
            config.setOutgoingText(outgoingSwatch.color());
            config.setIncomingText(incomingSwatch.color());
            config.setTextSize((Integer) textSize.getValue());
            config.setBuddyNameWidth((Integer) buddyNameWidth.getValue());
            app.prepareStationId();
            app.saveConfig();
            app.onAirSettingsSaved();
            app.applyChatColors(originalOutgoing, originalIncoming);
            app.applyChatFont();
            app.refreshFrequencyUnit();
            app.refreshBuddies();
            app.refreshLogQsoButtons();
            committed[0] = true;
            dispose();
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                app.detachProgramSettings(ProgramSettingsDialog.this);
                if (!committed[0]) {
                    config.setTextSize(originalTextSize);
                    app.applyChatFont();
                }
            }
        });
        app.attachProgramSettings(this);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(save);

        JScrollPane formScroll = new JScrollPane(form,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        formScroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        formScroll.getVerticalScrollBar().setUnitIncrement(16);
        formScroll.setPreferredSize(new Dimension(760, 680));

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        add(formScroll, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(owner);
    }

    /** Nothing is saved, and the window stays open to put it right. */
    private void refuse(JTextField field, String why) {
        JOptionPane.showMessageDialog(this, why, "On-air reports", JOptionPane.WARNING_MESSAGE);
        field.requestFocusInWindow();
        field.selectAll();
    }

    /** Push a CQ-editor save into the open settings fields so a later Save keeps it. */
    public void showSavedCq(String canned, String footer, int repeat) {
        cannedCqArea.setText(canned == null ? "" : canned);
        cqFooterArea.setText(footer == null ? "" : footer);
        cqRepeatSpinner.setValue(repeat);
    }

    private static JTextArea multiline(String text, String tip) {
        JTextArea area = new JTextArea(text == null ? "" : text, 3, 24);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        area.setToolTipText(tip);
        return area;
    }

    private static void addRow(JPanel form, Component row) {
        if (row instanceof JComponent component) {
            component.setAlignmentX(Component.LEFT_ALIGNMENT);
            Dimension pref = component.getPreferredSize();
            component.setMaximumSize(new Dimension(Integer.MAX_VALUE, Math.max(pref.height, 1)));
        }
        form.add(row);
    }

    private static JPanel section(String title) {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(title),
                new EmptyBorder(4, 6, 6, 6)));
        return box;
    }

    private static JPanel sideBySide(Component... parts) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        for (Component part : parts) {
            row.add(part);
        }
        return row;
    }

    private static JPanel labeled(String label, java.awt.Component field) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.add(new JLabel(label), BorderLayout.WEST);
        p.add(field, BorderLayout.CENTER);
        return p;
    }

    /**
     * Two columns. The left checkbox stays at the left edge. The right checkbox starts
     * at the midpoint, so its box sits on the center of the settings form.
     */
    private static JPanel checkboxColumns(JCheckBox... boxes) {
        JPanel grid = new JPanel(new GridLayout(0, 2, 16, 2));
        for (JCheckBox box : boxes) {
            box.setHorizontalAlignment(SwingConstants.LEADING);
            grid.add(box);
        }
        return grid;
    }

    /** Label plus a field that keeps its preferred width instead of stretching across the row. */
    private static JPanel compactLabeled(String label, Component field) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        p.add(new JLabel(label));
        p.add(field);
        return p;
    }

    /** Keep a numeric spinner about three digits wide. */
    private static void narrowSpinner(JSpinner spinner) {
        if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
            editor.getTextField().setColumns(3);
        }
    }

    /** Palette (swatches) plus HSB saturation. Null when the chooser is cancelled. */
    private Color chooseColor(Color current) {
        JColorChooser chooser = new JColorChooser(current);
        JLabel demo = new JLabel("RR 73 OM SK");
        demo.setOpaque(true);
        demo.setBackground(UiColors.TRANSCRIPT_BG);
        demo.setForeground(current);
        demo.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 16));
        demo.setBorder(new EmptyBorder(8, 12, 8, 12));
        ChangeListener preview = e -> demo.setForeground(chooser.getColor());
        chooser.getSelectionModel().addChangeListener(preview);
        chooser.setPreviewPanel(demo);

        Color[] picked = {null};
        JDialog dialog = JColorChooser.createDialog(this, "Text color", true, chooser,
                e -> picked[0] = chooser.getColor(),
                null);
        dialog.setVisible(true);
        chooser.getSelectionModel().removeChangeListener(preview);
        return picked[0];
    }

    /** Paints its own fill so the current color stays visible on the Windows look-and-feel. */
    private static final class ColorSwatch extends JButton {
        private Color color;

        ColorSwatch(Color color) {
            this.color = color == null ? Color.BLACK : color;
            setPreferredSize(new Dimension(36, 22));
            setMinimumSize(new Dimension(36, 22));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setOpaque(false);
            setToolTipText("Choose color");
        }

        Color color() {
            return color;
        }

        void setColor(Color color) {
            this.color = color == null ? Color.BLACK : color;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            int x = 2;
            int y = 2;
            int w = Math.max(1, getWidth() - 4);
            int h = Math.max(1, getHeight() - 4);
            g2.setColor(color);
            g2.fillRect(x, y, w, h);
            g2.setColor(Color.DARK_GRAY);
            g2.drawRect(x, y, w - 1, h - 1);
            g2.dispose();
        }
    }
}
