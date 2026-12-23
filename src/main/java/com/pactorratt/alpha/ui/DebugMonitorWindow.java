package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.CommandBox;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.modem.TrafficLine;
import com.pactorratt.alpha.modem.TrafficReader;
import com.pactorratt.alpha.app.AppController;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Live view of the raw traffic with the modem, as hex and as text, one line for each message. The modem's
 * {@link TrafficReader} decides what a message is.
 */
public final class DebugMonitorWindow extends JFrame implements ToolHost.Watcher {

    private static final int MAX_CHARS = 200_000;
    private static final int RX_IDLE_FLUSH_MS = 250;

    private final AppController app;
    private final JTextArea textArea = new JTextArea();
    private final JButton pauseButton = new JButton("Pause");
    /** What the modem needs filled in to send a command. */
    private final List<JTextField> commandFields = new ArrayList<>();
    private final JPanel sendRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    private final JButton sendButton = new JButton("Send");
    private volatile boolean paused;

    private volatile TrafficReader reader;
    private final Timer rxIdleFlushTimer;

    public DebugMonitorWindow(AppController app) {
        super("TNC Debug Monitor");
        this.app = app;
        rxIdleFlushTimer = new Timer(RX_IDLE_FLUSH_MS, e -> flushRxIdle());
        rxIdleFlushTimer.setRepeats(false);
        applyModem();
        buildUi();
        Runnable stopWatching = app.toolHost().watch(this);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                rxIdleFlushTimer.stop();
                flushRxIdle();
                stopWatching.run();
            }
        });
        setSize(720, 420);
        setLocationByPlatform(true);
    }

    private void buildUi() {
        getContentPane().setBackground(UiColors.WINDOW_BG);
        setLayout(new BorderLayout(6, 6));

        textArea.setEditable(false);
        textArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        textArea.setBackground(UiColors.TRANSCRIPT_BG);
        textArea.setLineWrap(false);

        JScrollPane scroll = new JScrollPane(textArea);
        scroll.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        JPanel south = new JPanel();
        south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
        south.setBackground(UiColors.PANEL_BG);
        south.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));

        JPanel controlsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        controlsRow.setBackground(UiColors.PANEL_BG);

        JButton clearButton = new JButton("Clear");
        clearButton.addActionListener(e -> {
            flushRxIdle();
            textArea.setText("");
        });

        pauseButton.addActionListener(e -> {
            paused = !paused;
            pauseButton.setText(paused ? "Resume" : "Pause");
            if (paused) {
                flushRxIdle();
            }
        });

        controlsRow.add(clearButton);
        controlsRow.add(pauseButton);

        sendRow.setBackground(UiColors.PANEL_BG);
        sendButton.addActionListener(e -> onSendClicked());

        south.add(controlsRow);
        south.add(Box.createVerticalStrut(4));
        south.add(sendRow);

        add(scroll, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
    }

    /** Reads and sends in the selected modem's way from now on. EDT. */
    public void applyModem() {
        reader = app.modemType().trafficReader();
        sendRow.removeAll();
        commandFields.clear();
        for (CommandBox box : app.modemType().commandBoxes()) {
            JTextField field = new JTextField(box.columns());
            // Lets a test build find it. Nothing in the program reads it.
            field.setName(box.label().toLowerCase(Locale.ROOT));
            commandFields.add(field);
            sendRow.add(new JLabel(box.label()));
            sendRow.add(field);
        }
        sendRow.add(sendButton);
        sendRow.setVisible(!commandFields.isEmpty());
        sendRow.revalidate();
        sendRow.repaint();
    }

    private void onSendClicked() {
        app.sendTyped(commandFields.stream().map(JTextField::getText).toList(), error -> {
            if (error != null) {
                JOptionPane.showMessageDialog(this, error, "TNC Debug Monitor", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    @Override
    public void traffic(boolean transmit, byte[] bytes) {
        if (paused) {
            return;
        }
        show(transmit, reader.read(transmit, bytes));
        if (!transmit) {
            SwingUtilities.invokeLater(rxIdleFlushTimer::restart);
        }
    }

    private void flushRxIdle() {
        show(false, reader.quiet());
    }

    private void show(boolean transmit, List<byte[]> messages) {
        for (byte[] message : messages) {
            appendNote(TrafficLine.of(transmit, message));
        }
    }

    /** A line of the program's own. Shown even while Pause is held. */
    public void appendNote(String line) {
        if (line == null || line.isEmpty()) {
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            appendLine(line);
        } else {
            SwingUtilities.invokeLater(() -> appendLine(line));
        }
    }

    private void appendLine(String line) {
        textArea.append(line);
        textArea.append("\n");
        trimIfNeeded();
        textArea.setCaretPosition(textArea.getDocument().getLength());
    }

    private void trimIfNeeded() {
        Document doc = textArea.getDocument();
        int len = doc.getLength();
        if (len <= MAX_CHARS) {
            return;
        }
        int excess = len - MAX_CHARS;
        try {
            doc.remove(0, excess);
        } catch (BadLocationException ignored) {
            // Best-effort trim; ignore if document changed concurrently.
        }
    }
}
