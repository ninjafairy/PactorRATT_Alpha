package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.config.Buddy;
import com.pactorratt.alpha.logging.Contact;
import com.pactorratt.alpha.logging.ContactTime;
import com.pactorratt.alpha.logging.DxKeeper;
import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;
import com.pactorratt.alpha.radio.HamBand;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Log QSO for DXKeeper. Its fields and rules are DXKeeper's; another logging program gets a window of
 * its own.
 *
 * <p>It is a separate window, not a dialog of the ARQ window. It never blocks a contact in progress, and
 * it stays open when a new link closes the ARQ window it came from.
 */
final class DxKeeperLogWindow extends JFrame {

    private static final Color PROBLEM_RED = new Color(0xB00000);
    private static final Pattern CALLSIGN = Pattern.compile("(?=.*[A-Z])(?=.*[0-9])[A-Z0-9]+(/[A-Z0-9]+)*");
    private static final Pattern POWER = Pattern.compile("[0-9]+(\\.[0-9]+)?");
    /** Room for a clock change between opening the window and pressing Log. */
    private static final int FUTURE_GRACE_SECONDS = 60;
    /** Contacts DXKeeper has, or may have. It logs a repeat twice, and can't be told to undo that. EDT. */
    private static final Set<String> DELIVERED = new HashSet<>();

    private final AppController app;
    private final Consumer<String> notice;
    private final Function<String, DxKeeper.Result> sender;

    private final JTextField call = new JTextField(20);
    private final JTextField name = new JTextField(20);
    private final JTextField qth = new JTextField(20);
    private final JTextField mode = new JTextField("Pactor", 20);
    private final JTextField frequency = new JTextField(20);
    private final TimeField begin;
    private final TimeField end;
    private final JTextField sent = new JTextField(20);
    private final JTextField received = new JTextField(20);
    private final JComboBox<String> band = new JComboBox<>();
    private final JTextField power = new JTextField(20);
    private final JTextArea message = new JTextArea(2, 30);
    private final JButton log = new JButton("Log");
    /** The name taken from the buddy list, so a changed callsign can replace it but never a typed one. */
    private String buddyName = "";

    /**
     * @param call   the other station, or blank
     * @param begin  when the link started, or null
     * @param notice shows the result on the window Log QSO was pressed on
     * @param sender delivers one message. Runs off the EDT
     */
    DxKeeperLogWindow(AppController app, String call, Instant begin, Instant end,
                      Consumer<String> notice, Function<String, DxKeeper.Result> sender) {
        super("Log QSO — DXKeeper");
        this.app = app;
        this.notice = notice;
        this.sender = sender;
        this.begin = new TimeField(begin);
        this.end = new TimeField(end);

        band.addItem("");
        for (HamBand b : HamBand.values()) {
            band.addItem(b.label());
        }
        frequency.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                showBand();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                showBand();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        this.call.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                fillBuddyName();
            }
        });

        this.call.setText(call);
        fillBuddyName();
        Frequency current = app.frequency();
        frequency.setText(current == null ? "" : current.digits(FrequencyUnit.MHZ));
        power.setText(app.config().getLogPower());

        mode.setToolTipText("Pactor is sent as PAC, DXKeeper's name for it.");
        frequency.setToolTipText("The main window's frequency, in MHz. Example: 14.0685");
        String timeTip = "Your PC's time. DXKeeper gets it in UTC. "
                + "Example: 2026-12-21 18:32. A time alone, such as 18:32, also works.";
        this.begin.field.setToolTipText(timeTip);
        this.end.field.setToolTipText(timeTip);
        band.setToolTipText("Follows TX freq. Change it here if you need to.");
        power.setToolTipText("Watts. Starts with the last power you logged. Blank uses DXKeeper's own default.");

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
        addRow(form, "Call", this.call);
        addRow(form, "Name", name);
        addRow(form, "QTH", qth);
        addRow(form, "Mode", mode);
        addRow(form, "TX freq (MHz)", frequency);
        addRow(form, "Begin (local time)", this.begin.field);
        addRow(form, "End (local time)", this.end.field);
        addRow(form, "Sent", sent);
        addRow(form, "Received", received);
        addRow(form, "TX band", band);
        addRow(form, "Power (W)", power);

        message.setEditable(false);
        message.setFocusable(false);
        message.setOpaque(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setFont(new JLabel().getFont());
        message.setBorder(BorderFactory.createEmptyBorder(2, 12, 2, 12));

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        log.addActionListener(e -> logContact());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(log);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        add(form, BorderLayout.NORTH);
        add(message, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(log);
        pack();
        setMinimumSize(getSize());
    }

    /** Opens the window over {@code owner}, sending to the DXKeeper on this PC. */
    static DxKeeperLogWindow open(Component owner, AppController app, String call, Instant begin, Instant end,
                                  Consumer<String> notice) {
        DxKeeperLogWindow window = new DxKeeperLogWindow(app, call, begin, end, notice,
                text -> DxKeeper.send(DxKeeper.HOST, DxKeeper.PORT, text));
        window.setLocationRelativeTo(owner);
        window.setVisible(true);
        return window;
    }

    private static void addRow(JPanel form, String label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(2, 0, 2, 10);
        JLabel text = new JLabel(label);
        text.setLabelFor(field);
        form.add(text, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(2, 0, 2, 0);
        form.add(field, c);
    }

    private void showBand() {
        Frequency typed = Frequency.parse(frequency.getText(), FrequencyUnit.MHZ);
        HamBand found = typed == null ? null : HamBand.of(typed);
        band.setSelectedItem(found == null ? "" : found.label());
    }

    private void fillBuddyName() {
        if (!name.getText().equals(buddyName)) {
            return;
        }
        Buddy buddy = app.findBuddy(call.getText());
        buddyName = buddy == null ? "" : buddy.name();
        name.setText(buddyName);
    }

    private String callsign() {
        return call.getText().trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Why the contact can't be sent, or null. A bad record raises an error box in DXKeeper while PactorRATT
     * still sees it as delivered, so it has to be caught here.
     */
    private String problem() {
        if (callsign().isEmpty()) {
            return at(call, "Enter the other station's callsign.");
        }
        if (!CALLSIGN.matcher(callsign()).matches()) {
            return at(call, "Call doesn't look like a callsign.");
        }
        if (mode.getText().isBlank()) {
            return at(mode, "Enter the mode.");
        }
        if (Frequency.parse(frequency.getText(), FrequencyUnit.MHZ) == null) {
            return at(frequency, "TX freq: " + Frequency.problem(frequency.getText(), FrequencyUnit.MHZ));
        }
        Instant started = begin.value();
        if (started == null) {
            return at(begin.field, "Enter Begin as a date and time, such as 2026-12-21 18:32.");
        }
        Instant ended = end.value();
        if (ended == null) {
            return at(end.field, "Enter End as a date and time, such as 2026-12-21 18:32.");
        }
        if (ended.isBefore(started)) {
            return at(end.field, "End is before Begin.");
        }
        if (ended.isAfter(Instant.now().plusSeconds(FUTURE_GRACE_SECONDS))) {
            return at(end.field, "End is in the future.");
        }
        String watts = power.getText().trim();
        if (!watts.isEmpty() && !POWER.matcher(watts).matches()) {
            return at(power, "Enter Power in watts, as a number only.");
        }
        return null;
    }

    private static String at(JTextField field, String problem) {
        field.requestFocusInWindow();
        return problem;
    }

    private Contact contact() {
        String station = app.tncMycall().isBlank() ? app.config().getCallsign() : app.tncMycall();
        return new Contact(callsign(), name.getText(), qth.getText(), mode.getText(),
                Frequency.parse(frequency.getText(), FrequencyUnit.MHZ), (String) band.getSelectedItem(),
                begin.value(), end.value(), sent.getText(), received.getText(), power.getText().trim(),
                station.trim());
    }

    private void logContact() {
        String problem = problem();
        if (problem != null) {
            show(problem, true);
            return;
        }
        Contact contact = contact();
        String key = contact.call() + " " + contact.begin().getEpochSecond();
        if (DELIVERED.contains(key) && !confirmRepeat(contact.call())) {
            return;
        }
        log.setEnabled(false);
        show("Sending to DXKeeper…", false);
        String text = DxKeeper.message(contact);
        app.debugLog().info("DXKeeper: sending " + text);
        Thread worker = new Thread(() -> {
            DxKeeper.Result result = sender.apply(text);
            SwingUtilities.invokeLater(() -> finished(contact, key, result));
        }, "dxkeeper-log");
        worker.setDaemon(true);
        worker.start();
    }

    /** Blocks this window only, so a contact in progress can go on. */
    private boolean confirmRepeat(String station) {
        Object[] options = {"Send again", "Cancel"};
        JOptionPane pane = new JOptionPane(
                "This contact with " + station + " was already sent, so DXKeeper may have it.\n"
                        + "Sending it again would log it twice.",
                JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, options[1]);
        JDialog dialog = pane.createDialog(this, "Log QSO");
        dialog.setModalityType(Dialog.ModalityType.DOCUMENT_MODAL);
        dialog.setVisible(true);
        dialog.dispose();
        return options[0].equals(pane.getValue());
    }

    private void finished(Contact contact, String key, DxKeeper.Result result) {
        app.debugLog().info("DXKeeper: " + result + " for " + contact.call());
        log.setEnabled(true);
        if (result == DxKeeper.Result.NOT_SENT) {
            report("DXKeeper isn't answering, so nothing was sent. Open DXKeeper, then press Log again.",
                    "DXKeeper isn't answering. " + contact.call() + " was not logged.");
            return;
        }
        DELIVERED.add(key);
        if (result == DxKeeper.Result.UNKNOWN) {
            report("The connection to DXKeeper broke. Look for this contact in DXKeeper before you send it again.",
                    "Look for " + contact.call() + " in DXKeeper. The connection broke while sending it.");
            return;
        }
        app.config().setLogPower(contact.powerWatts());
        app.saveConfig();
        notice.accept("Sent to DXKeeper: " + contact.call() + ".");
        dispose();
    }

    /** Keeps this window and its fields for another try. Closed already, the notice line has to say it. */
    private void report(String here, String elsewhere) {
        if (isDisplayable()) {
            show(here, true);
        } else {
            notice.accept(elsewhere);
        }
    }

    private void show(String text, boolean problem) {
        message.setForeground(problem ? PROBLEM_RED : Color.BLACK);
        message.setText(text);
    }

    /** One time box. Text left as it was filled in keeps its exact instant, even when clocks go back. */
    private static final class TimeField {
        private final JTextField field = new JTextField(20);
        private final ZoneId zone = ZoneId.systemDefault();
        private final Instant filled;
        private final String filledText;

        TimeField(Instant filled) {
            this.filled = filled;
            this.filledText = ContactTime.show(filled, zone);
            field.setText(filledText);
        }

        Instant value() {
            String text = field.getText().trim();
            return filled != null && text.equals(filledText)
                    ? filled
                    : ContactTime.parse(text, zone, Instant.now());
        }
    }
}
