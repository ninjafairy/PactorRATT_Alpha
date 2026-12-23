package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.hostmode.HostSession;
import com.pactorratt.alpha.hostmode.TncInitializer;
import com.pactorratt.alpha.modem.ToolHost;
import com.pactorratt.alpha.modem.TrafficLine;
import com.pactorratt.alpha.ui.UiColors;
import java.io.IOException;
import java.util.function.Consumer;
import com.pactorratt.alpha.hostmode.HostFrameCodec;
import com.pactorratt.alpha.hostmode.LinkMessageParser;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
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

/**
 * Debug view of Host CTL {@code $50} frames (link messages and UBIT 10 status pushes).
 * Radio buttons send Host {@code UB10 ON} / {@code UB10 OFF}.
 */
final class Ubit10MonitorWindow extends JFrame implements ToolHost.Watcher {

    private static final int MAX_CHARS = 200_000;

    private final ToolHost host;
    private final JTextArea textArea = new JTextArea();
    private final JButton pauseButton = new JButton("Pause");
    private final JRadioButton enableButton = new JRadioButton("Enable");
    private final JRadioButton disableButton = new JRadioButton("Disable");
    private volatile boolean paused;
    private boolean syncingRadios;
    private boolean radiosBusy;

    private final HostFrameCodec.FrameParser rxParser = new HostFrameCodec.FrameParser();
    private final Object rxLock = new Object();

    Ubit10MonitorWindow(ToolHost host) {
        super("TNC UBIT 10");
        this.host = host;
        Runnable stopWatching = host.watch(this);
        buildUi();
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                stopWatching.run();
            }
        });
        setSize(720, 420);
        setLocationByPlatform(true);
        connected();
    }

    private void buildUi() {
        getContentPane().setBackground(UiColors.WINDOW_BG);
        setLayout(new BorderLayout(6, 6));

        JPanel north = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        north.setBackground(UiColors.PANEL_BG);
        north.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        north.add(new JLabel("UBIT 10:"));

        ButtonGroup group = new ButtonGroup();
        group.add(enableButton);
        group.add(disableButton);
        disableButton.setSelected(true);
        enableButton.setBackground(UiColors.PANEL_BG);
        disableButton.setBackground(UiColors.PANEL_BG);
        enableButton.addActionListener(e -> onRadioChosen(true));
        disableButton.addActionListener(e -> onRadioChosen(false));
        north.add(enableButton);
        north.add(disableButton);

        JButton clearButton = new JButton("Clear");
        clearButton.addActionListener(e -> textArea.setText(""));
        pauseButton.addActionListener(e -> {
            paused = !paused;
            pauseButton.setText(paused ? "Resume" : "Pause");
        });
        north.add(clearButton);
        north.add(pauseButton);

        textArea.setEditable(false);
        textArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        textArea.setBackground(UiColors.TRANSCRIPT_BG);
        textArea.setLineWrap(false);

        JScrollPane scroll = new JScrollPane(textArea);
        scroll.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));

        add(north, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
    }

    /** Asks the TNC whether UBIT 10 is on, and sets the radio buttons to match. */
    @Override
    public void connected() {
        setRadiosBusy(true);
        query(enabled -> {
            applyRadioState(enabled);
            setRadiosBusy(false);
        });
    }

    private void onRadioChosen(boolean enable) {
        if (syncingRadios || radiosBusy) {
            return;
        }
        setRadiosBusy(true);
        set(enable, error -> {
            setRadiosBusy(false);
            if (error != null) {
                applyRadioState(!enable);
                JOptionPane.showMessageDialog(this, error, "TNC UBIT 10", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    private void applyRadioState(Boolean enabled) {
        syncingRadios = true;
        try {
            if (Boolean.TRUE.equals(enabled)) {
                enableButton.setSelected(true);
            } else {
                disableButton.setSelected(true);
            }
        } finally {
            syncingRadios = false;
        }
    }

    private void setRadiosBusy(boolean busy) {
        radiosBusy = busy;
        enableButton.setEnabled(!busy);
        disableButton.setEnabled(!busy);
    }

    /** {@code answer} runs on the event thread, with null when the TNC is offline or its reply makes no sense. */
    private void query(Consumer<Boolean> answer) {
        HostSession session = Pk232ModemDriver.sessionOf(host);
        if (session == null) {
            SwingUtilities.invokeLater(() -> answer.accept(null));
            return;
        }
        work("ubit10-query", () -> {
            Boolean enabled = null;
            try {
                enabled = TncInitializer.parseUbitEnabled(
                        session.sendCommand("UB10", Pk232ModemDriver.COMMAND_TIMEOUT_MS).text());
                host.debugLog().info("UBIT 10 query: " + (enabled == null ? "(unknown)" : enabled));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                host.debugLog().info("UBIT 10 query failed: " + Pk232ModemDriver.reason(e));
            }
            Boolean found = enabled;
            SwingUtilities.invokeLater(() -> answer.accept(found));
        });
    }

    /** {@code done} runs on the event thread, with null when it worked, or why it didn't. */
    private void set(boolean enable, Consumer<String> done) {
        HostSession session = Pk232ModemDriver.sessionOf(host);
        if (session == null) {
            SwingUtilities.invokeLater(() -> done.accept(Pk232ModemDriver.NO_SESSION));
            return;
        }
        String command = enable ? "UB10 ON" : "UB10 OFF";
        work("ubit10-set", () -> {
            String error = null;
            try {
                HostSession.CommandResponse response =
                        session.sendCommand(command, Pk232ModemDriver.COMMAND_TIMEOUT_MS);
                Boolean now = TncInitializer.parseUbitEnabled(response.text());
                if (!response.ok() && now == null) {
                    error = command + " failed, status=0x" + Integer.toHexString(response.statusCode);
                } else if (now != null && now != enable) {
                    error = "TNC UBIT 10 is still " + (now ? "ON" : "OFF") + " after " + command + ".";
                } else {
                    host.debugLog().info("UBIT 10 set " + (enable ? "ON" : "OFF"));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                error = "UBIT 10 command interrupted.";
            } catch (IOException e) {
                error = Pk232ModemDriver.reason(e);
            }
            String result = error;
            SwingUtilities.invokeLater(() -> done.accept(result));
        });
    }

    private static void work(String name, Runnable work) {
        Thread worker = new Thread(work, name);
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void traffic(boolean transmit, byte[] data) {
        if (paused || transmit) {
            return;
        }
        List<HostFrameCodec.Frame> frames = new ArrayList<>();
        synchronized (rxLock) {
            for (byte b : data) {
                HostFrameCodec.Frame frame = rxParser.feed(b);
                if (frame != null && (frame.ctl & 0xFF) == 0x50) {
                    frames.add(frame);
                }
            }
        }
        for (HostFrameCodec.Frame frame : frames) {
            String raw = TrafficLine.of(false, frame.raw);
            String decoded = LinkMessageParser.describe(frame);
            if (decoded == null) {
                decoded = "unrecognized $50 frame";
            }
            String line = raw + System.lineSeparator() + "  " + decoded;
            SwingUtilities.invokeLater(() -> appendBlock(line));
        }
    }

    private void appendBlock(String block) {
        textArea.append(block);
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
        }
    }
}
