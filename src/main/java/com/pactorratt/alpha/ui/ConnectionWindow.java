package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.BuildInfo;
import com.pactorratt.alpha.app.CallsignLineParser;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.CommitMode;
import com.pactorratt.alpha.config.MacroFile;
import com.pactorratt.alpha.logging.LoggingProgram;
import com.pactorratt.alpha.modem.LinkState;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.MenuSelectionManager;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.FontMetrics;
import java.awt.KeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.Rectangle;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.KeyEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The ARQ or FEC window: transcript, Compose, controls, macros and status. The ARQ window also shows the text that waits
 * for this station's turn to send.
 */
public final class ConnectionWindow extends JFrame {

    public enum Kind {
        LISTEN,
        ARQ
    }

    private static final char BACKSPACE = 0x08;
    private static final String CQ_TIP = "Sends your CQ. Right-click to edit it.";
    private static final String FEC_SENDING_TIP = "FEC is being sent. Wait until it is over, or press Abort.";
    private static final Color MAILBOX_RED = Color.RED;
    private static final Color MAILBOX_RED_DIM = new Color(0x8B0000);
    private static final Color ABORT_FAINT_RED = new Color(255, 220, 220);
    /** Halfway between idle pink and pure red. The lighter step of the armed pulse. */
    private static final Color ABORT_BRIGHT_RED = new Color(255, 110, 110);
    /** Former lighter armed color. The darker step of the armed pulse. */
    private static final Color ABORT_PULSE_RED = new Color(255, 0, 0);
    /** The line Windows draws around its buttons. */
    private static final Color BUTTON_LINE = new Color(0xAD, 0xAD, 0xAD);
    private static final int ABORT_ARM_MS = 5000;
    private static final int ABORT_PRESS_MS = 400;
    private static final int ABORT_AGAIN_MS = 600;
    private static final String ABORT_COMPLETE_LINE =
            "[Abort sequence complete, unsent data cleared]";
    private static final String ABORT_ATTEMPTED_LINE = "[Abort attempted]";
    private static final String ABORT_RETRY_LINE = "[Abort failed retrying...]";
    private static final String ABORT_SUCCESS_LINE = "[Abort successful]";
    private static final String ABORT_FAILURE_LINE =
            "[Abort Failure] [Abort Failure] [Abort Failure]";
    private static final int ABORT_FAILURE_LINES = 5;
    /** Dark green: bright green is hard to read on the white transcript. */
    private static final Color ABORT_SUCCESS_GREEN = new Color(0, 128, 0);
    private static final DateTimeFormatter TRANSCRIPT_DATE = DateTimeFormatter.ofPattern("MM-dd-yy");
    private static final DateTimeFormatter STAMP_HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter STAMP_DATE = DateTimeFormatter.ofPattern("dd-MM-yy HH:mm");
    /** Marks timestamp characters so inbound backspace cannot delete them. */
    private static final String TIMESTAMP_MARK = "transcriptTimestamp";
    private static final Color MAILBOX_PURPLE = new Color(0xD8, 0xB4, 0xFE);
    private static final int MAILBOX_FLASH_MS = 500;
    private static final int MAILBOX_HIDE_MS = 3000;
    private static final int EDGE = 8;
    /** How wide the buttons beside Compose are. */
    private static final int SIDE_WIDTH = 78;
    private static final int MACRO_KEYS = 12;

    private final AppController app;
    private final Kind kind;
    private final String titleCall;

    private final JTextPane transcript = new JTextPane();
    /** ARQ only: text that waits for this station's turn to send. */
    private final JTextArea appTxBuffer = new JTextArea(2, 20);
    private final JTextArea compose;
    /** Enter never presses the button that has the focus in this window. F1 to F12 press the macro buttons. */
    private final KeyEventDispatcher keyDispatcher = this::dispatchKey;
    /** ARQ only. */
    private final JLabel roleLabel = new JLabel();
    private final TxChip txChip = new TxChip();
    private final JLabel speedLabel = new JLabel();
    private final JLabel modemLabel = new JLabel();
    /** ARQ only. */
    private JLabel mycallLabel;
    private DirectionArrow directionArrow;
    private final JLabel noticeLabel = new JLabel(" ");
    private final JButton sendButton = new JButton("Send");
    /** ARQ only: warns under Send when the modem's mailbox is on. Null in the FEC window. */
    private JButton mailboxButton;
    private Timer mailboxFlashTimer;
    private Timer mailboxHideTimer;
    private boolean mailboxFlashLit;
    private boolean mailboxUiClosed;
    private final List<JButton> controlButtons = new ArrayList<>();
    /** FEC window only; null on ARQ. Disabled while Modem → XMIT Inhibit is on. */
    private JButton sendFecButton;
    private JButton cqButton;
    private JButton abortButton;
    /** FEC only. Session state; not saved. Checked means the next new ARQ window loads Away Msg. */
    private JCheckBox awayCheck;
    /** Set when this ARQ window minimized FEC. Closing it puts FEC back on these bounds. */
    private boolean restoreFecOnClose;
    /** Set when the start of this link closed the FEC window. A new one may open once it is over. */
    private boolean reopenListenOnClose;
    /** Last non-iconified bounds. Iconified {@link #getBounds()} is not the restored frame. */
    private Rectangle restoredBounds;
    /** ARQ only. Stays enabled while IRS or a handover hold is active. */
    private JButton seizeButton;
    /** Not in {@link #controlButtons}, so it works during IRS and after the link ends. */
    private JButton logQsoButton;
    /** The Log QSO window opened from here, until it is closed. */
    private JFrame logQsoWindow;
    /** ARQ only: when the link started and ended. Null for a preview, and end is null while linked. */
    private Instant linkStartedAt;
    private Instant linkEndedAt;
    /** FEC window only. What is picked isn't saved, but the custom FEC is. Null on ARQ. */
    private FecPicker fecPicker;
    private JPanel fecModeRow;
    /** Set the tips that say how the modem does something. */
    private final List<Runnable> modemTips = new ArrayList<>();
    private JPanel macroPanel;
    private final List<JButton> macroButtons = new ArrayList<>();
    /** The macro key that is down, so that holding it presses the button once. Else 0. */
    private int macroKeyDown;
    private JSplitPane contentSplit;
    private JPanel bottomPane;
    /** After the first fit, later layouts only grow the button area so a user-dragged divider is kept. */
    private boolean buttonAreasFitted;

    private volatile boolean sessionActive = true;
    /** ARQ only: null until the modem says. Until then text is held as if IRS. */
    private LinkState.Role role;
    /** The link's speed, or null until the modem says. */
    private LinkState.Speed speed;
    /**
     * Set on HO press, before the modem has it. Locks every Controls button except Abort, Seize link,
     * and Save transcript, and holds chat in Waiting to send, until the modem shows IRS (the changeover
     * was consumed) then ISS again. Presses happen while ISS, so the next IRS counts.
     */
    private volatile boolean handoverLocked;
    private boolean handoverSawIrs;
    private boolean handoverSeenIssSinceLock;
    /** How long after a changeover the end of the other station's text still counts as sent before it. */
    private static final long LATE_TEXT_NANOS = 1_000_000_000L;
    /** Own text that waited and was shown at the last changeover, with its place in the transcript, or null. */
    private String releasedText;
    private int releasedFrom;
    private int releasedTo;
    private long releasedAt;
    /** Current inbound line, after backspaces. The FEC window looks for callsigns in it when it ends. */
    private final StringBuilder inboundLine = new StringBuilder();
    private Consumer<String> inboundLineListener;
    /** Demo ARQ window: cycles every link-status chip state. Ignores live updates. */
    private Timer txPreviewTimer;
    private Timer arrowSpeedTimer;
    private int txPreviewStep;
    private boolean statusPreview;
    /** Preview only: chevrons point at Mycall when true, at the connected call when false. */
    private boolean previewTowardLocal = true;
    /** Dead ARQ chip stays DEAD and ignores later status bytes. */
    private boolean linkStatusFrozen;
    private enum AbortArm {
        IDLE, ARMED, SENDING
    }
    private AbortArm abortArm = AbortArm.IDLE;
    private Timer abortLabelTimer;
    private long abortArmDeadlineMs;
    /** Selection captured on mouse press, before a popup trigger can clear it. */
    private int popupSelStart;
    private int popupSelEnd;
    private int popupClickPos;

    public ConnectionWindow(AppController app, Kind kind, String titleCall) {
        // Who it is comes first, so that the taskbar shows it.
        super((kind == Kind.LISTEN ? "FEC" : titleCall + " — ARQ") + " — PactorRATT" + BuildInfo.titleTag());
        this.app = app;
        this.kind = kind;
        this.titleCall = titleCall;
        // In the FEC window it also has the room of the text that waits.
        compose = new JTextArea(kind == Kind.LISTEN ? 6 : 3, 20);
        // Names let a test build find these. Nothing in the program reads them.
        transcript.setName("transcript");
        appTxBuffer.setName("appTx");
        compose.setName("compose");
        noticeLabel.setName("notice");
        roleLabel.setName("role");
        txChip.setName("linkStatus");
        buildUi();
        applyModem();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                applyConnectionMinimumWidth();
                scheduleFitButtonAreas();
            }

            @Override
            public void windowClosing(WindowEvent e) {
                attemptClose();
            }

            @Override
            public void windowDeactivated(WindowEvent e) {
                // Another window may get to see that the key goes up.
                macroKeyDown = 0;
            }

            @Override
            public void windowClosed(WindowEvent e) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
                mailboxUiClosed = true;
                stopMailboxUi();
                stopArqTxPreview();
                stopAbortArm();
                if (directionArrow != null) {
                    directionArrow.stop();
                }
            }
        });
        WindowPlacement.apply(this,
                kind == Kind.LISTEN ? app.config().getWindowFec() : app.config().getWindowArq(),
                WindowPlacement.CONNECTION_WIDTH,
                WindowPlacement.CONNECTION_HEIGHT);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                captureRestoredBounds();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                captureRestoredBounds();
            }
        });
        captureRestoredBounds();
        applyConnectionMinimumWidth();
        applyControlLocks();
        if (kind == Kind.ARQ) {
            beginMailboxCheck();
        }
    }

    /**
     * Takes the role and speed from the modem's news. Any part it doesn't mention is left as it was.
     * IRS→ISS drains Waiting to send to the modem ({@link #flushIss}).
     */
    public void applyLinkState(LinkState news) {
        if (news.speed() != null) {
            this.speed = news.speed();
        }
        if (news.role() != null && sessionActive && kind == Kind.ARQ) {
            if (news.role() == LinkState.Role.IRS) {
                if (handoverLocked && handoverSeenIssSinceLock) {
                    handoverSawIrs = true;
                }
                role = LinkState.Role.IRS;
            } else if (!isIss()) {
                if (handoverLocked) {
                    handoverSeenIssSinceLock = true;
                    if (handoverSawIrs) {
                        unlockHandoverControls();
                    }
                }
                flushIss();
                return;
            } else if (handoverLocked) {
                handoverSeenIssSinceLock = true;
            }
        }
        refreshStatus();
    }

    public Kind kind() {
        return kind;
    }

    /** False too while the role isn't known. */
    public boolean isIss() {
        return role == LinkState.Role.ISS;
    }

    /** Null until the modem says. */
    public LinkState.Role role() {
        return role;
    }

    public boolean isHandoverLocked() {
        return handoverLocked;
    }

    /**
     * Lock Controls (except Abort, Seize link, and Save transcript) and hold chat in Waiting to send.
     * EDT. Returns false if already locked or the session is dead.
     */
    public boolean lockHandoverControls() {
        if (!sessionActive || handoverLocked) {
            return false;
        }
        handoverLocked = true;
        handoverSawIrs = false;
        handoverSeenIssSinceLock = true;
        refreshStatus();
        return true;
    }

    /**
     * Clear the handover hold. EDT. If this was a failed send and we are still ISS,
     * what waits goes out now. The IRS→ISS path calls this while still IRS, then
     * {@link #flushIss()} once, so that path does not send twice.
     */
    public void unlockHandoverControls() {
        boolean flushQueued = handoverLocked && sessionActive && isIss();
        handoverLocked = false;
        handoverSawIrs = false;
        handoverSeenIssSinceLock = false;
        if (flushQueued) {
            flushIss();
        } else {
            refreshStatus();
        }
    }

    /**
     * ARQ: while IRS or a handover hold, only Abort and Seize link stay enabled.
     * A dead ARQ link disables Abort. FEC Abort is enabled only while this app is
     * sending FEC and no ARQ link is active. Send FEC and CQ are disabled then, and while
     * XMIT Inhibit is on. Save transcript is not in {@link #controlButtons}.
     */
    private void applyControlLocks() {
        boolean holdControls = kind == Kind.ARQ && sessionActive && (!isIss() || handoverLocked);
        boolean fecSending = app.isFecSendInProgress();
        boolean fecAbort = kind == Kind.LISTEN && fecSending && !app.hasActiveArq();
        boolean xmitInhibited = app.isXmitInhibited();
        for (JButton b : controlButtons) {
            if (b == abortButton && statusPreview) {
                b.setEnabled(true);
            } else if (b == abortButton && kind == Kind.LISTEN) {
                if (!fecAbort && abortArm == AbortArm.ARMED) {
                    restoreAbortIdle();
                }
                b.setEnabled(fecAbort);
            } else if (b == abortButton || b == seizeButton) {
                b.setEnabled(sessionActive);
            } else if (b == sendFecButton || b == cqButton) {
                b.setEnabled(sessionActive && !xmitInhibited && !fecSending);
                b.setToolTipText(xmitInhibited ? MainWindow.XMIT_INHIBIT_TIP : fecSending ? FEC_SENDING_TIP
                        : b == cqButton ? cqTip()
                        : app.tip("Sends what is in Compose to everyone who listens", ModemAction.SEND_FEC, ""));
            } else {
                b.setEnabled(sessionActive && !holdControls);
            }
        }
    }

    /** Shows what the selected modem can do and how it does it, and hides what it can't. EDT. */
    public void applyModem() {
        modemTips.forEach(Runnable::run);
        if (kind == Kind.ARQ) {
            seizeButton.setVisible(app.hasFeature(Feature.SEIZE));
        } else {
            boolean fec = app.hasFec();
            sendFecButton.setVisible(fec);
            cqButton.setVisible(fec);
            abortButton.setVisible(fec);
            fecPicker.offer(app.fec(), app.customFec());
            Look.seeThrough(fecPicker);
            fecModeRow.setVisible(fecPicker.isVisible());
        }
        applyControlLocks();
        scheduleFitButtonAreas();
    }

    /** EDT. Re-apply the control locks after a FEC send starts or ends, or XMIT Inhibit changes. */
    public void refreshControlLocks() {
        applyControlLocks();
    }

    /** IRS, or a handover that has not yet been consumed. Chat stays in Waiting to send. ARQ only. */
    private boolean holdsOutboundChat() {
        return !isIss() || handoverLocked;
    }

    public boolean isSessionActive() {
        return sessionActive;
    }

    public void setSessionActive(boolean active) {
        this.sessionActive = active;
        if (kind == Kind.ARQ) {
            if (active && linkStartedAt == null) {
                linkStartedAt = Instant.now();
            } else if (!active && linkStartedAt != null && linkEndedAt == null) {
                linkEndedAt = Instant.now();
            }
        }
        if (!active && kind == Kind.ARQ && !statusPreview && abortArm == AbortArm.ARMED) {
            restoreAbortIdle();
        }
        if (!active) {
            handoverLocked = false;
            handoverSawIrs = false;
            handoverSeenIssSinceLock = false;
        }
        compose.setEditable(active);
        sendButton.setEnabled(active);
        refreshStatus();
    }

    public void showNotice(String text) {
        boolean blank = text == null || text.isBlank();
        noticeLabel.setText(blank ? " " : text);
        // The end is cut off in a narrow window.
        noticeLabel.setToolTipText(blank ? null : text);
    }

    /** Listen only: completed inbound lines (no trailing newline), after backspaces. */
    public void setInboundLineListener(Consumer<String> listener) {
        this.inboundLineListener = listener;
    }

    /** Append text from the other station to the transcript. EDT-safe. */
    public void appendRemoteText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        Runnable r = () -> applyInboundTranscript(normalized);
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    /**
     * Inbound only: print text, with a backspace erasing on the current line.
     * Does not delete a newline or walk onto the previous line; extra BS is consumed.
     */
    private void applyInboundTranscript(String normalized) {
        if (normalized == null || normalized.isEmpty()) {
            return;
        }
        String own = takeBackReleased();
        StringBuilder pending = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == BACKSPACE) {
                if (inboundLine.length() > 0) {
                    inboundLine.deleteCharAt(inboundLine.length() - 1);
                }
                if (pending.length() > 0) {
                    if (pending.charAt(pending.length() - 1) != '\n') {
                        pending.deleteCharAt(pending.length() - 1);
                    }
                } else {
                    backspaceCurrentTranscriptLine();
                }
            } else if (c == '\n') {
                finishInboundLine();
                pending.append(c);
            } else {
                inboundLine.append(c);
                pending.append(c);
            }
        }
        if (pending.length() > 0) {
            appendTranscript(pending.toString(), incomingColor());
        }
        if (own != null) {
            showReleased(own);
        }
    }

    /**
     * Some modems report the changeover up to a quarter of a second before the end of the other station's text. That end
     * belongs ahead of the own text that waited, so this takes the own text out of the transcript again.
     *
     * @return the text to show again after it, or null if nothing was taken out
     */
    private String takeBackReleased() {
        String own = releasedText;
        releasedText = null;
        StyledDocument doc = transcript.getStyledDocument();
        // Not when something else was shown since.
        if (own == null || !isIss() || System.nanoTime() - releasedAt > LATE_TEXT_NANOS
                || doc.getLength() != releasedTo) {
            return null;
        }
        try {
            doc.remove(releasedFrom, releasedTo - releasedFrom);
            return own;
        } catch (BadLocationException e) {
            return null;
        }
    }

    private void showReleased(String own) {
        releasedText = own;
        releasedFrom = transcript.getStyledDocument().getLength();
        ensureTranscriptNewline();
        appendTranscript(own, outgoingColor());
        releasedTo = transcript.getStyledDocument().getLength();
    }

    /**
     * Shows a line that isn't text from the other station, so it isn't searched for callsigns. EDT.
     */
    public void appendConnectFrame(String line) {
        appendTranscript(line.replace("\r\n", "\n").replace('\r', '\n'), incomingColor());
    }

    private void finishInboundLine() {
        if (kind != Kind.LISTEN) {
            inboundLine.setLength(0);
            return;
        }
        String line = inboundLine.toString();
        inboundLine.setLength(0);
        Consumer<String> listener = inboundLineListener;
        if (listener != null) {
            listener.accept(line);
        }
    }

    /**
     * Delete one character from the current transcript line (after the last {@code \n}).
     * No-op if the line is empty. Does not delete local grey text if it is somehow last.
     */
    private void backspaceCurrentTranscriptLine() {
        StyledDocument doc = transcript.getStyledDocument();
        int len = doc.getLength();
        if (len <= 0) {
            return;
        }
        try {
            String existing = doc.getText(0, len);
            if (existing.endsWith("\n")) {
                return;
            }
            AttributeSet attrs = doc.getCharacterElement(len - 1).getAttributes();
            if (Boolean.TRUE.equals(attrs.getAttribute(TIMESTAMP_MARK))) {
                return;
            }
            Color fg = StyleConstants.getForeground(attrs);
            if (sameColor(fg, outgoingColor())) {
                return;
            }
            doc.remove(len - 1, 1);
            transcript.setCaretPosition(doc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    private void buildUi() {
        Look.icon(this);
        transcript.setEditable(false);
        transcript.setBackground(UiColors.TRANSCRIPT_BG);
        transcript.setComponentPopupMenu(transcriptMenu());
        appTxBuffer.setEditable(false);
        appTxBuffer.setBackground(UiColors.TRANSCRIPT_BG);
        appTxBuffer.setComponentPopupMenu(new TextMenu(appTxBuffer, () -> appTxBuffer.setText(""),
                Look.item("Edit", this::editAppTxBuffer)));
        compose.setComponentPopupMenu(new TextMenu(compose, () -> compose.setText("")));
        for (JTextComponent text : List.of(transcript, appTxBuffer, compose)) {
            text.setFont(chatFont());
            text.setMargin(new Insets(1, 3, 1, 3));
        }
        for (JTextArea typed : List.of(appTxBuffer, compose)) {
            typed.setLineWrap(true);
            typed.setWrapStyleWord(true);
        }

        // The transcript gets whatever room there is. The other two stay as high as they are.
        JPanel texts = new JPanel(new BorderLayout(0, 4));
        texts.setBorder(BorderFactory.createEmptyBorder(4, EDGE, 0, EDGE));
        texts.add(block("Transcript", transcript), BorderLayout.CENTER);
        if (kind == Kind.ARQ) {
            JPanel composeRow = new JPanel(new BorderLayout(6, 0));
            composeRow.add(block("Compose", compose), BorderLayout.CENTER);
            composeRow.add(besideCompose(), BorderLayout.EAST);
            JPanel below = new JPanel(new BorderLayout(0, 4));
            below.add(block("Waiting to send", appTxBuffer), BorderLayout.NORTH);
            below.add(composeRow, BorderLayout.CENTER);
            texts.add(below, BorderLayout.SOUTH);
        } else {
            texts.add(block("Compose", compose), BorderLayout.SOUTH);
        }

        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        // A titled border is drawn two pixels inside its box.
        bottom.setBorder(BorderFactory.createEmptyBorder(0, EDGE - 2, 0, EDGE - 2));
        noticeLabel.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        bottom.add(flat(noticeLabel));
        bottom.add(flat(kind == Kind.ARQ ? arqControls() : fecControls()));
        bottom.add(macros());
        bottom.add(flat(statusRow()));
        bottomPane = bottom;

        contentSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, texts, bottom);
        contentSplit.setResizeWeight(1.0);
        contentSplit.setOneTouchExpandable(true);
        contentSplit.setContinuousLayout(true);
        contentSplit.setDividerSize(8);
        contentSplit.setBorder(null);
        setLayout(new BorderLayout());
        add(contentSplit, BorderLayout.CENTER);
        Look.beige(getContentPane());
        scheduleFitButtonAreas();
        refreshStatus();
    }

    /** A text under its name. */
    private static JPanel block(String name, JTextComponent text) {
        JLabel label = new JLabel(name);
        label.setLabelFor(text);
        JScrollPane scroll = new JScrollPane(text);
        scroll.setBorder(BorderFactory.createLineBorder(UiColors.LINE));
        JPanel block = new JPanel(new BorderLayout(0, 1));
        block.add(label, BorderLayout.NORTH);
        block.add(scroll, BorderLayout.CENTER);
        return block;
    }

    /** Takes the whole width, and no more height than it needs. */
    private static JComponent flat(JComponent part) {
        JPanel row = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, getPreferredSize().height);
            }

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        row.add(part);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    private JPopupMenu transcriptMenu() {
        transcript.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                popupSelStart = transcript.getSelectionStart();
                popupSelEnd = transcript.getSelectionEnd();
                popupClickPos = transcript.viewToModel2D(e.getPoint());
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (kind == Kind.LISTEN && e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    SwingUtilities.invokeLater(ConnectionWindow.this::populateDoubleClickedCallsign);
                }
            }
        });
        JMenuItem populate = Look.item("Populate callsign", this::populateCallsignFromHighlight);
        JMenuItem[] own = kind == Kind.LISTEN ? new JMenuItem[] {populate} : new JMenuItem[0];
        return new TextMenu(transcript, this::clearTranscript, own) {
            @Override
            public void show(Component invoker, int x, int y) {
                restorePopupSelection();
                populate.setEnabled(hasSelection());
                super.show(invoker, x, y);
            }
        };
    }

    /** Send, and the room for the mailbox button, so that nothing moves when that shows up. ARQ only. */
    private JPanel besideCompose() {
        sendButton.setToolTipText("Sends what is in Compose, or holds it until it is your turn");
        // The next text can be typed right away.
        sendButton.setRequestFocusEnabled(false);
        sendButton.addActionListener(e -> commitComposeLines());
        mailboxButton = new MailboxAlertButton();
        mailboxButton.setFont(sendButton.getFont().deriveFont(Font.BOLD));
        mailboxButton.setVisible(false);
        mailboxButton.addActionListener(e -> turnMailboxOff());
        JPanel mailbox = new JPanel(new BorderLayout());
        mailbox.setPreferredSize(new Dimension(SIDE_WIDTH, 38));
        mailbox.add(mailboxButton);

        JPanel column = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 3));
        // The buttons start where the box for the text does.
        column.setBorder(BorderFactory.createEmptyBorder(new JLabel("X").getPreferredSize().height - 2, 0, 0, 0));
        column.add(Look.fix(sendButton, SIDE_WIDTH));
        column.add(Look.fix(mailbox));
        int height = column.getInsets().top + sendButton.getPreferredSize().height + 38 + 2 * 3;
        column.setPreferredSize(new Dimension(SIDE_WIDTH, height));
        return column;
    }

    /** ARQ shows whose turn it is and who is linked. The FEC window has no turns, and everyone can listen. */
    private JPanel statusRow() {
        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
        row.setBorder(BorderFactory.createEmptyBorder(6, 2, 6, 2));
        List<List<JComponent>> parts = new ArrayList<>(List.of(List.of(txChip), List.of(speedLabel), List.of(modemLabel)));
        if (kind == Kind.ARQ) {
            mycallLabel = new JLabel();
            mycallLabel.setFont(Look.bold());
            directionArrow = new DirectionArrow();
            JLabel peerLabel = new JLabel(bareCall());
            peerLabel.setFont(Look.bold());
            parts.addFirst(List.of(roleLabel));
            parts.add(3, List.of(mycallLabel, directionArrow, peerLabel));
        }
        for (List<JComponent> part : parts) {
            if (row.getComponentCount() > 0) {
                row.add(Look.line());
            }
            for (JComponent piece : part) {
                if (piece != part.getFirst()) {
                    row.add(Box.createHorizontalStrut(5));
                }
                piece.setAlignmentY(CENTER_ALIGNMENT);
                row.add(piece);
            }
        }
        row.add(Box.createHorizontalGlue());
        return row;
    }

    /** Without how the link got here. */
    private String bareCall() {
        String call = titleCall == null ? "" : titleCall.replace(AppController.LONG_PATH_SUFFIX, "").trim();
        return call.isEmpty() ? "–" : call;
    }

    /**
     * Give the bottom pane its preferred height so both button bars show without a scrollbar.
     * Extra space stays in the chat. After the first fit, only grow the bars when wrapping or
     * new macros need more room.
     */
    private void scheduleFitButtonAreas() {
        SwingUtilities.invokeLater(this::ensureButtonAreasFit);
    }

    private void ensureButtonAreasFit() {
        if (contentSplit == null || bottomPane == null || contentSplit.getHeight() <= 0) {
            return;
        }
        bottomPane.invalidate();
        int pref = bottomPane.getPreferredSize().height;
        int current = contentSplit.getHeight() - contentSplit.getDividerLocation() - contentSplit.getDividerSize();
        if (buttonAreasFitted && current >= pref - 1) {
            return;
        }
        int loc = contentSplit.getHeight() - contentSplit.getDividerSize() - pref;
        if (loc < 80) {
            loc = 80;
        }
        contentSplit.setDividerLocation(loc);
        buttonAreasFitted = true;
    }

    /** Outer width of an ARQ or FEC window. Same floor for both. */
    private static final int CONNECTION_MIN_WIDTH = 580;
    private static final int CONNECTION_MIN_HEIGHT = 440;

    @Override
    public void setBounds(int x, int y, int width, int height) {
        int[] clamped = WindowPlacement.clampWidth(this, x, width, CONNECTION_MIN_WIDTH);
        super.setBounds(clamped[0], y, clamped[1], height);
        captureRestoredBounds();
    }

    /** ARQ and FEC cannot be narrowed past the control boxes. */
    private void applyConnectionMinimumWidth() {
        WindowPlacement.installMinimumWidth(this, CONNECTION_MIN_WIDTH, CONNECTION_MIN_HEIGHT,
                WindowPlacement.CONNECTION_HEIGHT);
    }

    @Override
    public Dimension getMinimumSize() {
        Dimension min = super.getMinimumSize();
        int height = min == null ? CONNECTION_MIN_HEIGHT : min.height;
        int width = min == null ? CONNECTION_MIN_WIDTH : Math.max(CONNECTION_MIN_WIDTH, min.width);
        return new Dimension(width, height);
    }

    private JPanel arqControls() {
        JPanel changeover = box("Changeover", new GridLayout(3, 1, 0, 3));
        changeover.add(control("Change over now!", "Hands the link over now and drops unsent text",
                ModemAction.CHANGEOVER_NOW, () -> app.arqHandoverNow(this)));
        changeover.add(control("Change over when sent", "Hands the link over once everything has been sent",
                ModemAction.SEND_THEN_CHANGEOVER, () -> app.arqHoAfterTxClear(this)));
        changeover.add(control("Canned changeover", "Sends the canned changeover text, then hands the link over",
                ModemAction.SEND_THEN_CHANGEOVER, () -> app.arqHoWithText(this)));

        JPanel left = new JPanel(new GridLayout(3, 1, 0, 3));
        left.add(control("Disconnect when sent", "Disconnects once everything has been sent, the text that waits too",
                ModemAction.SEND_THEN_DISCONNECT, () -> app.arqDiscAfterTxClear(this)));
        left.add(control("Canned disconnect", "Sends the canned disconnect text, then disconnects",
                ModemAction.SEND_THEN_DISCONNECT, () -> app.arqDiscWithText(this)));
        JPanel right = new JPanel(new GridLayout(3, 1, 0, 3));
        right.add(control("Disconnect now", "Disconnects now and drops unsent text",
                ModemAction.DISCONNECT_NOW, () -> app.arqDisconnectNow(this)));
        right.add(saveTranscriptButton());
        right.add(logQsoButton());
        JPanel disconnect = box("Disconnect and log", new GridLayout(1, 2, 4, 0));
        disconnect.add(left);
        disconnect.add(right);

        JPanel emergency = box("Emergency", new GridLayout(3, 1, 0, 3));
        emergency.add(abortControl("Forces the link down", "Press twice."));
        // Not one of controlButtons, so nothing ever disables it: not IRS, a handover, a dead link or a closed connection.
        JButton anyway = Look.button("Disconnect anyway", () -> app.arqEmergencyDisconnect(this));
        tip(anyway, "Disconnects now, whichever station is sending, and drops unsent text", ModemAction.DISCONNECT_NOW,
                "Always available.");
        emergency.add(anyway);
        seizeButton = control("Seize link", "Takes the link while the other station is sending", ModemAction.SEIZE,
                () -> app.arqSeize(this));
        emergency.add(seizeButton);

        // The outer two get what their names need, and the middle one the rest, so both edges line up with the texts.
        JPanel row = new JPanel(new BorderLayout(2, 0));
        row.add(growing(changeover), BorderLayout.WEST);
        row.add(disconnect, BorderLayout.CENTER);
        row.add(growing(emergency), BorderLayout.EAST);
        slim(row);
        return row;
    }

    /** One of the outer boxes. In a window wider than usual, all four columns of buttons grow by the same. */
    private static JPanel growing(JPanel box) {
        JPanel outer = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                size.width += Math.max(0, getParent().getWidth() - WindowPlacement.CONNECTION_WIDTH) / 4;
                return size;
            }
        };
        outer.add(box);
        return outer;
    }

    /** Less space beside the names, so that all of them fit in the narrowest window. */
    private static void slim(Container in) {
        for (Component c : in.getComponents()) {
            if (c instanceof JButton button) {
                button.setMargin(new Insets(2, 7, 2, 7));
            } else if (c instanceof Container inner) {
                slim(inner);
            }
        }
    }

    private JPanel fecControls() {
        sendFecButton = control("Send FEC", this::sendFec);
        // The next text can be typed right away.
        sendFecButton.setRequestFocusEnabled(false);
        cqButton = control("CQ", this::sendCq);
        cqButton.addMouseListener(new MouseAdapter() {
            private void showEditor(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    CqDialog.open(ConnectionWindow.this, app);
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                showEditor(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                showEditor(e);
            }
        });
        fecPicker = new FecPicker(app::saveCustomFec);
        fecModeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        fecModeRow.add(Box.createHorizontalStrut(10));
        fecModeRow.add(new JLabel("FEC mode"));
        fecModeRow.add(Box.createHorizontalStrut(10));
        fecModeRow.add(fecPicker);
        JPanel first = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        first.add(sendFecButton);
        first.add(Box.createHorizontalStrut(4));
        first.add(cqButton);
        first.add(fecModeRow);

        awayCheck = Form.check("Away", false);
        awayCheck.setToolTipText("While ticked, the next new ARQ window has your away message ready to send");
        JPanel second = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        second.add(awayCheck);
        second.add(Box.createHorizontalStrut(10));
        second.add(Look.fix(abortControl("Stops the FEC send", "Press twice. Only works while FEC is being sent."), SIDE_WIDTH));
        second.add(Box.createHorizontalStrut(4));
        second.add(saveTranscriptButton());
        second.add(Box.createHorizontalStrut(4));
        second.add(logQsoButton());

        JPanel controls = box("Controls", new BorderLayout(0, 3));
        controls.add(first, BorderLayout.NORTH);
        controls.add(second, BorderLayout.SOUTH);
        return controls;
    }

    private static JPanel box(String title, LayoutManager layout) {
        JPanel box = new JPanel(layout);
        box.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title),
                BorderFactory.createEmptyBorder(0, 3, 3, 3)));
        return box;
    }

    private JButton saveTranscriptButton() {
        JButton save = Look.button("Save transcript", this::saveChat);
        save.setToolTipText("Saves the transcript to a file");
        return save;
    }

    private JButton logQsoButton() {
        logQsoButton = new JButton("Log QSO");
        logQsoButton.addActionListener(e -> logQso());
        refreshLogQsoButton();
        return logQsoButton;
    }

    /** Disabled while there is no logging program in the settings. EDT. */
    public void refreshLogQsoButton() {
        LoggingProgram program = app.config().getLoggingProgram();
        boolean chosen = program != LoggingProgram.NONE;
        logQsoButton.setEnabled(chosen);
        logQsoButton.setToolTipText(chosen
                ? "Logs this contact in " + program
                : "Choose a logging program in Settings → Program… first");
    }

    /** Opens the chosen program's own log window, or brings back the one already open from here. */
    private void logQso() {
        if (logQsoWindow != null && logQsoWindow.isDisplayable()) {
            logQsoWindow.setExtendedState(JFrame.NORMAL);
            logQsoWindow.toFront();
            return;
        }
        String call = linkStartedAt == null ? "" : bareCall();
        Instant end = linkEndedAt == null ? Instant.now() : linkEndedAt;
        switch (app.config().getLoggingProgram()) {
            case NONE -> {
            }
            case DXKEEPER -> logQsoWindow =
                    DxKeeperLogWindow.open(this, app, call, linkStartedAt, end, this::showNotice);
        }
    }

    /** The macro buttons go over as many rows as they need. Rows there is no room for can be scrolled to. */
    private static final class MacroPanel extends JPanel implements Scrollable {
        MacroPanel() {
            super(new WrapLayout(FlowLayout.LEFT, 3, 2));
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(visibleRect.height - 16, 16);
        }
    }

    /** The tip is set now and again whenever the modem changes. */
    private void tip(JButton b, String plain, ModemAction how, String more) {
        modemTips.add(() -> b.setToolTipText(app.tip(plain, how, more)));
    }

    private JButton control(String label, String plain, ModemAction how, Runnable action) {
        JButton b = control(label, action);
        tip(b, plain, how, "");
        return b;
    }

    private JButton control(String label, Runnable action) {
        JButton b = Look.button(label, action);
        controlButtons.add(b);
        return b;
    }

    private JButton abortControl(String plain, String more) {
        abortButton = new FaintAbortButton("Abort");
        tip(abortButton, plain, ModemAction.ABORT, more);
        abortButton.addActionListener(e -> onAbortPressed());
        controlButtons.add(abortButton);
        return abortButton;
    }

    private JScrollPane macros() {
        macroPanel = new MacroPanel();
        macroPanel.setBorder(BorderFactory.createTitledBorder("Macros"));
        JScrollPane scroll = new JScrollPane(macroPanel,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        reloadMacros();
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setMinimumSize(new Dimension(80, 48));
        scroll.setAlignmentX(LEFT_ALIGNMENT);
        scroll.getViewport().addChangeListener(e -> {
            macroPanel.invalidate();
            macroPanel.revalidate();
            scheduleFitButtonAreas();
        });
        return scroll;
    }

    /** Rebuild macro buttons from {@code config/macros.ini}. EDT. */
    public void reloadMacros() {
        if (macroPanel == null) {
            return;
        }
        macroPanel.removeAll();
        macroButtons.clear();
        for (MacroFile.Macro macro : app.loadMacros()) {
            JButton b = macroButton(macro.name());
            macroButtons.add(b);
            b.setToolTipText((macroButtons.size() > MACRO_KEYS ? "" : "F" + macroButtons.size() + " presses it too. ")
                    + "Right-click to edit it.");
            b.addActionListener(e -> {
                if (!sessionActive) {
                    showNotice(macro.name() + " — session is not active.");
                    return;
                }
                app.runMacro(this, macro);
            });
            b.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        MacroEditDialog.open(ConnectionWindow.this, app, macro);
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        MacroEditDialog.open(ConnectionWindow.this, app, macro);
                    }
                }
            });
            macroPanel.add(b);
        }
        JButton add = macroButton("New…");
        add.setToolTipText("Makes a new macro");
        add.addActionListener(e -> MacroEditDialog.openNew(this, app));
        macroPanel.add(add);
        Look.seeThrough(macroPanel);
        macroPanel.revalidate();
        macroPanel.repaint();
        scheduleFitButtonAreas();
    }

    /** Doesn't take the focus from the text. */
    private static JButton macroButton(String name) {
        JButton button = new JButton(name);
        button.setRequestFocusEnabled(false);
        return Look.fix(button, Math.max(60, button.getPreferredSize().width + Look.ROUNDING));
    }

    /**
     * Append one macro line to Compose. An empty line becomes a blank line.
     * Does not send. EDT.
     *
     * @return false when the session is not active
     */
    public boolean appendMacroComposeLine(String line) {
        if (!sessionActive) {
            return false;
        }
        String existing = compose.getText();
        if (existing == null) {
            existing = "";
        }
        if (!existing.isEmpty() && !existing.endsWith("\n")) {
            compose.append("\n");
        }
        if (line == null || line.isEmpty()) {
            compose.append("\n");
        } else {
            compose.append(line);
        }
        compose.setCaretPosition(compose.getDocument().getLength());
        return true;
    }

    /**
     * Stage one {@code >} macro line the same way as Send, without sending it yet.
     * IRS and a pending handover queue the line in Waiting to send. ARQ ISS paints the
     * transcript and returns the text the caller must transmit. In the FEC window only its Send FEC
     * and CQ transmit, so there the line goes to Compose. EDT.
     */
    public MacroSendStage stageMacroSendLine(String line) {
        if (!sessionActive) {
            return MacroSendStage.stopped();
        }
        if (line == null || line.isEmpty()) {
            return MacroSendStage.held();
        }
        if (kind == Kind.LISTEN) {
            appendMacroComposeLine(line);
            return MacroSendStage.held();
        }
        if (holdsOutboundChat()) {
            if (!appTxBuffer.getText().isEmpty()) {
                appTxBuffer.append("\n");
            }
            appTxBuffer.append(line);
            return MacroSendStage.held();
        }
        ensureTranscriptNewline();
        appendTranscript(line.endsWith("\n") ? line : line + "\n", outgoingColor());
        return MacroSendStage.sending(line);
    }

    /** Outcome of staging one send-prefix macro line. */
    public record MacroSendStage(boolean inactive, String transmit) {
        static MacroSendStage stopped() {
            return new MacroSendStage(true, null);
        }

        static MacroSendStage held() {
            return new MacroSendStage(false, null);
        }

        static MacroSendStage sending(String line) {
            return new MacroSendStage(false, line);
        }
    }

    /** Keys for this window, before any part of it gets them. */
    private boolean dispatchKey(KeyEvent e) {
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() != this
                || MenuSelectionManager.defaultManager().getSelectedPath().length > 0) {
            return false;
        }
        if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyChar() == '\n') {
            if (e.getID() == KeyEvent.KEY_PRESSED) {
                enterPressed(e.isShiftDown());
            }
            // Never for the button that has the focus.
            return true;
        }
        int macro = e.getKeyCode() - KeyEvent.VK_F1;
        if (macro < 0 || macro >= Math.min(MACRO_KEYS, macroButtons.size())) {
            return false;
        }
        if (e.getID() == KeyEvent.KEY_RELEASED) {
            // Also while Shift or the like is held down.
            macroKeyDown = 0;
        }
        if (e.getModifiersEx() != 0) {
            return false;
        }
        if (e.getID() == KeyEvent.KEY_PRESSED && macroKeyDown != e.getKeyCode()) {
            macroKeyDown = e.getKeyCode();
            macroButtons.get(macro).doClick();
        }
        return true;
    }

    /** With Shift, in message mode and in the FEC window, Enter only starts a new line. */
    private void enterPressed(boolean shift) {
        if (kind == Kind.LISTEN || shift || app.config().getCommitMode() != CommitMode.LINE) {
            insertComposeNewline();
        } else {
            commitComposeLines();
        }
    }

    private void insertComposeNewline() {
        if (!compose.isEditable()) {
            return;
        }
        compose.replaceSelection("\n");
    }

    /**
     * Commit every Compose line, including blank lines. IRS and a pending handover queue
     * the block in Waiting to send. ISS paints it and sends it. An empty Compose does nothing. ARQ only.
     */
    private void commitComposeLines() {
        if (!sessionActive || kind != Kind.ARQ) {
            return;
        }
        String text = compose.getText();
        if (text == null || text.isEmpty()) {
            return;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        compose.setText("");
        if (holdsOutboundChat()) {
            appendAppTx(normalized);
            return;
        }
        ensureTranscriptNewline();
        String forTranscript = normalized.endsWith("\n") ? normalized : normalized + "\n";
        appendTranscript(forTranscript, outgoingColor());
        app.sendOutboundChat(this, normalized);
    }

    /** Append a compose block to Waiting to send. Blank lines inside {@code text} are kept. */
    private void appendAppTx(String text) {
        String existing = appTxBuffer.getText();
        if (existing == null || existing.isEmpty()) {
            appTxBuffer.setText(text);
            return;
        }
        appTxBuffer.append("\n");
        appTxBuffer.append(text);
    }


    /**
     * Drain Waiting to send to grey transcript and mark local ISS. Returns the drained text
     * (empty if the buffer was blank). Does not send it — the caller does.
     * EDT.
     */
    public String drainAppTxBufferToTranscript() {
        if (!sessionActive || kind != Kind.ARQ) {
            return "";
        }
        String pending = appTxBuffer.getText();
        if (pending == null) {
            pending = "";
        }
        boolean changedOver = !isIss();
        role = LinkState.Role.ISS;
        if (pending.isBlank()) {
            // No new line yet: the end of the other station's text can still come after the changeover.
            refreshStatus();
            return "";
        }
        showReleased(pending.endsWith("\n") ? pending : pending + "\n");
        if (changedOver) {
            releasedAt = System.nanoTime();
        } else {
            releasedText = null;
        }
        appTxBuffer.setText("");
        refreshStatus();
        return pending;
    }

    /**
     * IRS→ISS: drain Waiting to send to grey transcript and send it.
     * Empty buffer still marks ISS so later commits go outbound.
     */
    private void flushIss() {
        if (!sessionActive || kind != Kind.ARQ) {
            return;
        }
        String pending = drainAppTxBufferToTranscript();
        if (pending.isBlank()) {
            return;
        }
        app.sendOutboundChat(this, pending);
    }

    /**
     * Paint a canned text, or FEC the modem has taken, on the transcript once, as grey local outbound.
     * Does not touch Compose, Waiting to send, or what is sent. EDT.
     */
    public void paintCannedLocalOutbound(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        if (normalized.isEmpty()) {
            return;
        }
        ensureTranscriptNewline();
        String forTranscript = normalized.endsWith("\n") ? normalized : normalized + "\n";
        appendTranscript(forTranscript, outgoingColor());
    }

    /**
     * Before local text: if the transcript has text that does not already end
     * on its own line, insert a newline so local outbound does not continue the last RX line.
     * No-op on an empty transcript (no leading blank line after connect). Nothing is sent.
     */
    private void ensureTranscriptNewline() {
        String existing = transcript.getText();
        if (existing == null || existing.isEmpty() || existing.endsWith("\n")) {
            return;
        }
        appendTranscript("\n", outgoingColor());
    }

    /** Sends all of Compose, once. If the modem doesn't take it, the text goes back. FEC window only. */
    private void sendFec() {
        if (!sessionActive || kind != Kind.LISTEN) {
            return;
        }
        String text = compose.getText();
        if (text.isBlank()) {
            showNotice("Send FEC — there is nothing in Compose yet.");
            return;
        }
        if (app.sendFec(this, text, "Send FEC", fecPicker.fec(), () -> putBack(text))) {
            compose.setText("");
        }
    }

    /** Ahead of what was typed in the meantime. */
    private void putBack(String text) {
        String typed = compose.getText();
        compose.setText(typed.isEmpty() ? text : text + (text.endsWith("\n") ? "" : "\n") + typed);
    }

    /** The CQ from the settings, with the FEC picked there. Leaves Compose alone. FEC window only. */
    private void sendCq() {
        if (!sessionActive || kind != Kind.LISTEN) {
            return;
        }
        String cq = app.config().cqFecPayload();
        if (cq.isBlank()) {
            showNotice("CQ — there is no CQ text yet. Right-click CQ to write one.");
            return;
        }
        app.sendFec(this, cq, AppController.CQ_ACTION, app.cqFec(), () -> {
        });
    }

    private String cqTip() {
        return app.hasFec() ? CQ_TIP + " Goes out as " + app.cqFec().label() + "." : CQ_TIP;
    }

    private void editAppTxBuffer() {
        if (!sessionActive || !holdsOutboundChat()) {
            showNotice("Edit — nothing is waiting to be sent.");
            return;
        }
        String composeText = compose.getText();
        String bufferText = appTxBuffer.getText();
        StringBuilder merged = new StringBuilder();
        if (!bufferText.isEmpty()) {
            merged.append(bufferText);
        }
        if (!composeText.isEmpty()) {
            if (!merged.isEmpty() && !merged.toString().endsWith("\n")) {
                merged.append('\n');
            }
            merged.append(composeText);
        }
        appTxBuffer.setText("");
        compose.setText(merged.toString());
        compose.setCaretPosition(compose.getDocument().getLength());
        compose.requestFocusInWindow();
    }

    private void clearTranscript() {
        StyledDocument doc = transcript.getStyledDocument();
        try {
            doc.remove(0, doc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    private void appendTranscript(String text, Color color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        StyledDocument doc = transcript.getStyledDocument();
        SimpleAttributeSet attrs = transcriptAttrs(color, false);
        SimpleAttributeSet stampAttrs = transcriptAttrs(color, true);
        try {
            StringBuilder chunk = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c != '\n' && atLineStart(doc, chunk)) {
                    flushChunk(doc, chunk, attrs);
                    String stamp = timestampPrefix();
                    if (!stamp.isEmpty()) {
                        doc.insertString(doc.getLength(), stamp, stampAttrs);
                    }
                }
                chunk.append(c);
            }
            flushChunk(doc, chunk, attrs);
            transcript.setCaretPosition(doc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    /** True when the next character would be the first on its line. */
    private static boolean atLineStart(StyledDocument doc, StringBuilder pending) throws BadLocationException {
        if (pending.length() > 0) {
            return pending.charAt(pending.length() - 1) == '\n';
        }
        int len = doc.getLength();
        if (len == 0) {
            return true;
        }
        return "\n".equals(doc.getText(len - 1, 1));
    }

    private static void flushChunk(StyledDocument doc, StringBuilder chunk, AttributeSet attrs)
            throws BadLocationException {
        if (chunk.length() == 0) {
            return;
        }
        doc.insertString(doc.getLength(), chunk.toString(), attrs);
        chunk.setLength(0);
    }

    private SimpleAttributeSet transcriptAttrs(Color color, boolean timestamp) {
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setForeground(attrs, color);
        StyleConstants.setFontFamily(attrs, Font.MONOSPACED);
        StyleConstants.setFontSize(attrs, app.config().getTextSize());
        if (timestamp) {
            attrs.addAttribute(TIMESTAMP_MARK, Boolean.TRUE);
        }
        return attrs;
    }

    /** Empty when timestamps are off. A trailing space separates the stamp from the text. */
    private String timestampPrefix() {
        int mode = app.config().getTranscriptTimestamp();
        LocalDateTime now = LocalDateTime.now();
        if (mode == AppConfig.TIMESTAMP_HM) {
            return "[" + now.format(STAMP_HM) + "] ";
        }
        if (mode == AppConfig.TIMESTAMP_DATE) {
            return "[" + now.format(STAMP_DATE) + "] ";
        }
        return "";
    }

    /**
     * Close-dialog Abort stays one press and uses {@link AppController#arqAbort}. The window closes once the link is
     * down, and otherwise stays with the failure on its transcript.
     * The control-button path is {@link #onAbortPressed}.
     */
    private void abortThenClose() {
        if (abortArm == AbortArm.SENDING) {
            showNotice("Abort — already trying. Close the window once the link is down.");
            return;
        }
        stopAbortTimers();
        abortArm = AbortArm.SENDING;
        showAbortPhase("Abort", ABORT_BRIGHT_RED);
        showNotice("Abort — this window closes once the link is down.");
        app.arqAbort(this, () -> {
            // The user may have closed it once the link was down.
            if (isDisplayable()) {
                closeNow();
            }
        }, () -> {
            restoreAbortIdle();
            showNotice("Abort — failed, so the link may still be up.");
        });
    }

    private void onAbortPressed() {
        if (abortArm == AbortArm.SENDING) {
            return;
        }
        if (kind == Kind.ARQ && !sessionActive && !statusPreview) {
            return;
        }
        if (kind == Kind.LISTEN && (!app.isFecSendInProgress() || app.hasActiveArq())) {
            return;
        }
        if (abortArm == AbortArm.ARMED) {
            confirmAbortPress();
            return;
        }
        startAbortArm();
    }

    private void startAbortArm() {
        stopAbortTimers();
        abortArm = AbortArm.ARMED;
        abortArmDeadlineMs = System.currentTimeMillis() + ABORT_ARM_MS;
        showAbortPhase("Press", ABORT_BRIGHT_RED);
        scheduleAbortLabel(ABORT_PRESS_MS, true);
    }

    /** Label and fill change together. Press is the lighter red, Again the darker red. */
    private void showAbortPhase(String label, Color fill) {
        abortButton.setText(label);
        abortButton.setBackground(fill);
        if (abortButton instanceof FaintAbortButton faint) {
            faint.setArmedLook(true);
        }
        abortButton.repaint();
    }

    /** After {@code delayMs}, show Again ({@code nextIsAgain}) or Press, until the 5 s deadline. */
    private void scheduleAbortLabel(int delayMs, boolean nextIsAgain) {
        if (abortLabelTimer != null) {
            abortLabelTimer.stop();
            abortLabelTimer = null;
        }
        if (abortArm != AbortArm.ARMED) {
            return;
        }
        long remaining = abortArmDeadlineMs - System.currentTimeMillis();
        if (remaining <= 0) {
            restoreAbortIdle();
            return;
        }
        int wait = (int) Math.min(delayMs, remaining);
        boolean deadline = remaining <= delayMs;
        abortLabelTimer = new Timer(wait, e -> {
            if (abortArm != AbortArm.ARMED) {
                return;
            }
            if (deadline || System.currentTimeMillis() >= abortArmDeadlineMs) {
                restoreAbortIdle();
                return;
            }
            if (nextIsAgain) {
                showAbortPhase("Again", ABORT_PULSE_RED);
            } else {
                showAbortPhase("Press", ABORT_BRIGHT_RED);
            }
            scheduleAbortLabel(nextIsAgain ? ABORT_AGAIN_MS : ABORT_PRESS_MS, !nextIsAgain);
        });
        abortLabelTimer.setRepeats(false);
        abortLabelTimer.start();
    }

    private void confirmAbortPress() {
        stopAbortTimers();
        if (kind == Kind.ARQ && (statusPreview || !sessionActive)) {
            showNotice("Abort — the modem is not connected.");
            restoreAbortIdle();
            return;
        }
        if (kind == Kind.LISTEN && (!app.isFecSendInProgress() || app.hasActiveArq())) {
            restoreAbortIdle();
            return;
        }
        abortArm = AbortArm.SENDING;
        showAbortPhase("Abort", ABORT_BRIGHT_RED);
        app.confirmLinkAbort(this, this::restoreAbortIdle);
    }

    private void restoreAbortIdle() {
        stopAbortTimers();
        abortArm = AbortArm.IDLE;
        if (abortButton == null) {
            return;
        }
        abortButton.setText("Abort");
        abortButton.setBackground(ABORT_FAINT_RED);
        if (abortButton instanceof FaintAbortButton faint) {
            faint.setArmedLook(false);
        }
        abortButton.repaint();
    }

    /** Stop the arm timers without changing the button. Safe if none are running. */
    private void stopAbortArm() {
        stopAbortTimers();
        abortArm = AbortArm.IDLE;
    }

    private void stopAbortTimers() {
        if (abortLabelTimer != null) {
            abortLabelTimer.stop();
            abortLabelTimer = null;
        }
    }

    /** Red transcript line once the modem was told to abort, before it is known to have worked. EDT. */
    public void paintAbortAttempted() {
        paintAbortTranscript(ABORT_ATTEMPTED_LINE, Color.RED);
    }

    /** Red transcript line before another abort try. EDT. */
    public void paintAbortRetrying() {
        paintAbortTranscript(ABORT_RETRY_LINE, Color.RED);
    }

    /** Dark-green transcript line once the link is down. EDT. */
    public void paintAbortSuccessful() {
        paintAbortTranscript(ABORT_SUCCESS_LINE, ABORT_SUCCESS_GREEN);
    }

    /** Five red lines after the tenth failed abort try. EDT. */
    public void paintAbortFailureBanner() {
        for (int i = 0; i < ABORT_FAILURE_LINES; i++) {
            paintAbortTranscript(ABORT_FAILURE_LINE, Color.RED);
        }
    }

    /** Red transcript line after a cleared abort. EDT. */
    public void paintAbortSequenceComplete() {
        paintAbortTranscript(ABORT_COMPLETE_LINE, Color.RED);
    }

    /** One transcript line, with a leading newline when the document does not already end on one. */
    private void paintAbortTranscript(String text, Color color) {
        String line = text + "\n";
        try {
            StyledDocument doc = transcript.getStyledDocument();
            int len = doc.getLength();
            if (len > 0 && !"\n".equals(doc.getText(len - 1, 1))) {
                line = "\n" + line;
            }
        } catch (BadLocationException ignored) {
        }
        appendTranscript(line, color);
    }

    private void populateDoubleClickedCallsign() {
        if (kind != Kind.LISTEN) {
            return;
        }
        String selected = transcript.getSelectedText();
        if (selected == null) {
            return;
        }
        String trimmed = selected.trim();
        if (!CallsignLineParser.isCallsign(trimmed)) {
            return;
        }
        pushCallsign(trimmed.toUpperCase(Locale.ROOT));
    }

    private void populateCallsignFromHighlight() {
        String selected = transcript.getSelectedText();
        if (selected == null || selected.isBlank()) {
            return;
        }
        String trimmed = selected.trim();
        String value = CallsignLineParser.isCallsign(trimmed)
                ? trimmed.toUpperCase(Locale.ROOT)
                : trimmed;
        pushCallsign(value);
    }

    private void pushCallsign(String value) {
        MainWindow main = app.mainWindow();
        if (main != null) {
            main.populateCallsign(value);
        }
    }

    /** Put back a highlight if the popup click landed inside it. */
    private void restorePopupSelection() {
        if (popupSelStart >= popupSelEnd) {
            return;
        }
        if (popupClickPos < popupSelStart || popupClickPos > popupSelEnd) {
            return;
        }
        int len = transcript.getDocument().getLength();
        int start = Math.min(popupSelStart, len);
        int end = Math.min(popupSelEnd, len);
        if (start < end) {
            transcript.select(start, end);
        }
    }

    /** Write this window's bounds into the matching settings slot. Does not save the file. */
    public void rememberBounds() {
        Rectangle bounds = placementBounds();
        String saved = bounds.x + "," + bounds.y + "," + bounds.width + "," + bounds.height;
        if (kind == Kind.LISTEN) {
            app.config().setWindowFec(saved);
        } else {
            app.config().setWindowArq(saved);
        }
    }

    private void captureRestoredBounds() {
        if ((getExtendedState() & ICONIFIED) != 0) {
            return;
        }
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        restoredBounds = getBounds();
    }

    /** Normal frame rectangle, including while this window is minimized. */
    public Rectangle placementBounds() {
        if ((getExtendedState() & ICONIFIED) != 0 && restoredBounds != null) {
            return new Rectangle(restoredBounds);
        }
        if (getWidth() > 0 && getHeight() > 0) {
            return getBounds();
        }
        return restoredBounds == null ? getBounds() : new Rectangle(restoredBounds);
    }

    public boolean isMinimized() {
        return (getExtendedState() & ICONIFIED) != 0;
    }

    public void minimizeToTaskbar() {
        setExtendedState(getExtendedState() | ICONIFIED);
    }

    /** Leave the taskbar and, when {@code bounds} is set, take that size and position. */
    public void restoreAt(Rectangle bounds) {
        setExtendedState(NORMAL);
        if (bounds != null) {
            setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
        }
        setVisible(true);
        toFront();
    }

    public boolean isAwayChecked() {
        return awayCheck != null && awayCheck.isSelected();
    }

    /** Clear the FEC Away box. An incoming link still reads whatever is checked later. */
    public void uncheckAway() {
        if (awayCheck != null) {
            awayCheck.setSelected(false);
        }
    }

    /** Compose has characters, including spaces. EDT. */
    public boolean hasComposeText() {
        String text = compose.getText();
        return text != null && !text.isEmpty();
    }

    /**
     * Clear Compose and paint it as local outbound, the same way Send does while ISS.
     * Returns the text to send, or empty. Does not send and does not queue Waiting to send. EDT.
     */
    public String takeComposeForHostSend() {
        if (!sessionActive || kind != Kind.ARQ) {
            return "";
        }
        String text = compose.getText();
        if (text == null || text.isEmpty()) {
            return "";
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        compose.setText("");
        ensureTranscriptNewline();
        String forTranscript = normalized.endsWith("\n") ? normalized : normalized + "\n";
        appendTranscript(forTranscript, outgoingColor());
        return normalized;
    }

    /** Place Away Msg in an empty TX buffer. Does not send. */
    public void preloadAwayText(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        appTxBuffer.setText(text.replace("\r\n", "\n").replace('\r', '\n'));
    }

    public void setRestoreFecOnClose(boolean restoreFecOnClose) {
        this.restoreFecOnClose = restoreFecOnClose;
    }

    public boolean restoresFecOnClose() {
        return restoreFecOnClose;
    }

    public void setReopenListenOnClose(boolean reopenListenOnClose) {
        this.reopenListenOnClose = reopenListenOnClose;
    }

    public boolean reopensListenOnClose() {
        return reopenListenOnClose;
    }

    private void saveChat() {
        String last = app.config().getTranscriptFolder();
        // With no folder, or one that is gone, it starts in Documents.
        JFileChooser chooser = new JFileChooser(last.isEmpty() ? null : new File(last));
        File dir = chooser.getCurrentDirectory();
        chooser.setSelectedFile(new File(dir, nextTranscriptFileName(dir)));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            Files.writeString(chooser.getSelectedFile().toPath(), transcript.getText(), StandardCharsets.UTF_8);
            showNotice("Transcript saved.");
            app.config().setTranscriptFolder(chooser.getSelectedFile().getParent());
            app.saveConfig();
        } catch (IOException e) {
            Popups.fail(this, "Transcript not saved", "The transcript couldn't be saved:\n" + e.getMessage());
        }
    }

    /**
     * First free name in {@code dir}. ARQ: {@code QSO with CALL on MM-dd-yy.txt}.
     * FEC: {@code FEC transcript MM-dd-yy.txt}. The second file is {@code (2)}.
     */
    private String nextTranscriptFileName(File dir) {
        String date = LocalDate.now().format(TRANSCRIPT_DATE);
        String base;
        if (kind == Kind.LISTEN) {
            base = "FEC transcript " + date;
        } else {
            String call = sanitizeFileToken(titleCall);
            if (call.isBlank()) {
                call = "UNKNOWN";
            }
            base = "QSO with " + call + " on " + date;
        }
        if (!new File(dir, base + ".txt").exists()) {
            return base + ".txt";
        }
        for (int n = 2; n < 10000; n++) {
            String name = base + " (" + n + ").txt";
            if (!new File(dir, name).exists()) {
                return name;
            }
        }
        return base + ".txt";
    }

    private static String sanitizeFileToken(String call) {
        if (call == null) {
            return "";
        }
        return call.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    /** Shows the link status chip. Nothing while this window is the demo cycle or dead. EDT. */
    public void showActivity(LinkState.Activity activity) {
        if (!statusPreview && !linkStatusFrozen) {
            txChip.setState(TxChip.stateFor(activity));
        }
    }

    /** Listen window while a live ARQ link owns the indicator. EDT. */
    public void showInactive() {
        if (statusPreview || linkStatusFrozen) {
            return;
        }
        txChip.setState(TxChip.State.INACTIVE);
    }

    /** Plain STANDBY, no background. EDT. */
    public void showStandby() {
        if (statusPreview || linkStatusFrozen) {
            return;
        }
        txChip.setState(TxChip.State.STANDBY);
    }

    /**
     * Dead ARQ chip. Later {@link #showActivity} and {@link #showInactive} calls do nothing.
     * EDT.
     */
    public void showDead() {
        if (statusPreview) {
            return;
        }
        linkStatusFrozen = true;
        txChip.setState(TxChip.State.DEAD);
        if (directionArrow != null) {
            directionArrow.setRunning(false);
        }
    }

    public boolean isLinkStatusFrozen() {
        return linkStatusFrozen;
    }

    /**
     * Demo ARQ window: cycle every chip state at 0.5 Hz. Chevron steps run at
     * 250 ms for 2 s, then 125 ms for 1 s, then the direction flips and the cycle repeats.
     * Visual only — does not enable the session or send anything.
     */
    public void startArqTxPreview() {
        if (kind != Kind.ARQ) {
            return;
        }
        stopArqTxPreview();
        statusPreview = true;
        linkStatusFrozen = false;
        if (abortButton != null) {
            abortButton.setEnabled(true);
        }
        txPreviewStep = 0;
        txChip.setState(TxChip.PREVIEW_STATES[0]);
        txPreviewTimer = new Timer(2000, e -> {
            txPreviewStep = (txPreviewStep + 1) % TxChip.PREVIEW_STATES.length;
            txChip.setState(TxChip.PREVIEW_STATES[txPreviewStep]);
        });
        txPreviewTimer.start();
        previewTowardLocal = true;
        applyPreviewArrow();
        schedulePreviewArrowSpeed(false);
    }

    /** Preview chase: lit chevron runs, and the whole row flips end every timer tick. */
    private void applyPreviewArrow() {
        if (directionArrow == null) {
            return;
        }
        roleLabel.setText(roleText(previewTowardLocal ? LinkState.Role.IRS : LinkState.Role.ISS));
        directionArrow.setTowardLocal(previewTowardLocal);
        directionArrow.setRunning(true);
    }

    /**
     * Preview only. {@code fast} is 125 ms steps for 1000 ms; otherwise 250 ms steps for 2000 ms.
     * When the fast phase ends, the chevrons reverse and the slow phase starts again.
     */
    private void schedulePreviewArrowSpeed(boolean fast) {
        if (arrowSpeedTimer != null) {
            arrowSpeedTimer.stop();
            arrowSpeedTimer = null;
        }
        if (directionArrow == null || !statusPreview) {
            return;
        }
        directionArrow.setStepMillis(fast ? DirectionArrow.STEP_200_MS : DirectionArrow.STEP_100_MS);
        arrowSpeedTimer = new Timer(fast ? 1000 : 2000, e -> {
            if (fast) {
                previewTowardLocal = !previewTowardLocal;
                applyPreviewArrow();
            }
            schedulePreviewArrowSpeed(!fast);
        });
        arrowSpeedTimer.setRepeats(false);
        arrowSpeedTimer.start();
    }

    private void stopArqTxPreview() {
        if (txPreviewTimer != null) {
            txPreviewTimer.stop();
            txPreviewTimer = null;
        }
        if (arrowSpeedTimer != null) {
            arrowSpeedTimer.stop();
            arrowSpeedTimer = null;
        }
        statusPreview = false;
        txChip.stopMotion();
        if (directionArrow != null) {
            directionArrow.stop();
        }
    }

    private void refreshStatus() {
        applyControlLocks();
        speedLabel.setText("Speed " + (speed == null ? "–" : speed.label()));
        modemLabel.setText(app.isTncConnected() ? "Modem connected" : "Modem offline");
        if (kind != Kind.ARQ) {
            return;
        }
        mycallLabel.setText(mycallText());
        if (!statusPreview) {
            roleLabel.setText(roleText(role));
            directionArrow.setStepMillis(DirectionArrow.stepMillis(speed));
            directionArrow.setTowardLocal(!isIss());
            directionArrow.setRunning(sessionActive && !linkStatusFrozen && role != null);
        }
    }

    /** With the short names too, which are in every book about Pactor. */
    private static String roleText(LinkState.Role role) {
        return role == null ? "Checking…" : role == LinkState.Role.ISS ? "Sending (ISS)" : "Receiving (IRS)";
    }

    private String mycallText() {
        String tncCall = app.tncMycall();
        if (tncCall != null && !tncCall.isBlank()) {
            return tncCall.trim();
        }
        String configured = app.config().getPactorCallsign();
        return configured == null || configured.isBlank() ? "–" : configured.trim();
    }

    private Font chatFont() {
        return new Font(Font.MONOSPACED, Font.PLAIN, app.config().getTextSize());
    }

    private Color outgoingColor() {
        return app.config().getOutgoingText();
    }

    private Color incomingColor() {
        return app.config().getIncomingText();
    }

    private static boolean sameColor(Color a, Color b) {
        return a != null && b != null && a.getRGB() == b.getRGB();
    }

    /** Apply the program text size to transcript, compose, and Waiting to send. EDT. */
    public void applyTextSize() {
        Font font = chatFont();
        transcript.setFont(font);
        compose.setFont(font);
        appTxBuffer.setFont(font);
        StyledDocument doc = transcript.getStyledDocument();
        int len = doc.getLength();
        if (len <= 0) {
            return;
        }
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setFontFamily(attrs, Font.MONOSPACED);
        StyleConstants.setFontSize(attrs, font.getSize());
        doc.setCharacterAttributes(0, len, attrs, false);
    }

    /**
     * Recolor transcript runs still painted with {@code previousOutgoing} or
     * {@code previousIncoming}. EDT.
     */
    public void applyTranscriptColors(Color previousOutgoing, Color previousIncoming) {
        Color outgoing = outgoingColor();
        Color incoming = incomingColor();
        StyledDocument doc = transcript.getStyledDocument();
        int len = doc.getLength();
        int pos = 0;
        while (pos < len) {
            Element el = doc.getCharacterElement(pos);
            int start = el.getStartOffset();
            int end = Math.min(el.getEndOffset(), len);
            if (end <= start) {
                break;
            }
            Color fg = StyleConstants.getForeground(el.getAttributes());
            Color next = null;
            if (sameColor(fg, previousOutgoing)) {
                next = outgoing;
            } else if (sameColor(fg, previousIncoming)) {
                next = incoming;
            }
            if (next != null && !sameColor(fg, next)) {
                SimpleAttributeSet attrs = new SimpleAttributeSet();
                StyleConstants.setForeground(attrs, next);
                doc.setCharacterAttributes(start, end - start, attrs, false);
            }
            pos = end;
        }
    }

    /**
     * After every ARQ window create, ask whether the modem's mailbox is on. On → flashing disable
     * button; no answer → purple unknown; off, or no mailbox → no button.
     */
    private void beginMailboxCheck() {
        if (mailboxButton == null) {
            return;
        }
        app.queryMailbox(enabled -> {
            if (mailboxUiClosed || mailboxButton == null) {
                return;
            }
            if (enabled == null) {
                showMailboxUnknown();
            } else if (enabled) {
                showMailboxDisableWarn();
            }
        });
    }

    private void showMailboxDisableWarn() {
        stopMailboxTimers();
        applyMailboxHtml("Disable", "mailbox", "The modem's own mailbox can answer the other station. Turns it off");
        mailboxButton.setEnabled(true);
        mailboxFlashLit = true;
        applyMailboxFlashPaint();
        mailboxButton.setVisible(true);
        mailboxFlashTimer = new Timer(MAILBOX_FLASH_MS, e -> {
            mailboxFlashLit = !mailboxFlashLit;
            applyMailboxFlashPaint();
        });
        mailboxFlashTimer.start();
    }

    private void showMailboxUnknown() {
        stopMailboxTimers();
        applyMailboxHtml("Mailbox", "unknown", "The modem didn't say if its own mailbox is on. Tries to turn it off");
        mailboxButton.setBackground(MAILBOX_PURPLE);
        mailboxButton.setEnabled(true);
        mailboxButton.setVisible(true);
    }

    private void showMailboxDisabledSolid() {
        stopMailboxTimers();
        applyMailboxHtml("Mailbox", "disabled", null);
        mailboxButton.setBackground(sendButton.getBackground());
        mailboxButton.setEnabled(false);
        mailboxButton.setVisible(true);
        mailboxButton.repaint();
    }

    private void hideMailboxSoon() {
        if (mailboxHideTimer != null) {
            mailboxHideTimer.stop();
        }
        mailboxHideTimer = new Timer(MAILBOX_HIDE_MS, e -> {
            if (mailboxButton != null) {
                mailboxButton.setVisible(false);
            }
        });
        mailboxHideTimer.setRepeats(false);
        mailboxHideTimer.start();
    }

    private void turnMailboxOff() {
        if (mailboxButton == null || !mailboxButton.isEnabled()) {
            return;
        }
        showMailboxDisabledSolid();
        app.turnMailboxOff(error -> {
            if (mailboxUiClosed || mailboxButton == null) {
                return;
            }
            if (error == null) {
                hideMailboxSoon();
            } else {
                showMailboxUnknown();
            }
        });
    }

    private void applyMailboxHtml(String line1, String line2, String tip) {
        mailboxButton.setText("<html><center><b>" + line1 + "<br>" + line2 + "</b></center></html>");
        mailboxButton.setToolTipText(tip);
        mailboxButton.setForeground(Color.BLACK);
    }

    private void applyMailboxFlashPaint() {
        mailboxButton.setBackground(mailboxFlashLit ? MAILBOX_RED : MAILBOX_RED_DIM);
        mailboxButton.repaint();
    }

    private void stopMailboxUi() {
        stopMailboxTimers();
    }

    private void stopMailboxTimers() {
        if (mailboxFlashTimer != null) {
            mailboxFlashTimer.stop();
            mailboxFlashTimer = null;
        }
        if (mailboxHideTimer != null) {
            mailboxHideTimer.stop();
            mailboxHideTimer = null;
        }
    }

    private void attemptClose() {
        if (kind == Kind.ARQ && sessionActive) {
            switch (Popups.ask(this, "Close connection", "An ARQ link is active. Disconnect ends it the normal way. "
                    + "Abort cuts it off now.", "Disconnect", "Abort", "Cancel")) {
                case 0 -> app.arqCloseDisconnect(this);
                case 1 -> abortThenClose();
                default -> {
                    // The window stays.
                }
            }
            return;
        }
        closeNow();
    }

    private void closeNow() {
        rememberBounds();
        app.saveConfig();
        app.onConnectionWindowClosed(this);
        dispose();
    }

    /**
     * Faint red fill that still shows under Windows system look-and-feel, which ignores
     * {@link JButton#setBackground}. Keeps the normal button border.
     */
    private static final class FaintAbortButton extends JButton {
        private static final String[] WIDTH_LABELS = {"Abort", "Press", "Again"};
        private static final Color ARMED_TEXT = Color.WHITE;
        private static final Color ARMED_OUTLINE = new Color(60, 0, 0);

        private final Font plainFont;
        private boolean armedLook;

        FaintAbortButton(String text) {
            super(text);
            setContentAreaFilled(false);
            setOpaque(false);
            setBackground(ABORT_FAINT_RED);
            setForeground(Color.BLACK);
            plainFont = getFont().deriveFont(Font.PLAIN);
            setFont(plainFont);
            lockLabelWidth();
        }

        @Override
        public void addNotify() {
            super.addNotify();
            lockLabelWidth();
        }

        /** Bold white label while Press / Again (and during the send) is on a red fill. */
        void setArmedLook(boolean armed) {
            this.armedLook = armed;
            setForeground(armed ? ARMED_TEXT : Color.BLACK);
            setFont(armed ? plainFont.deriveFont(Font.BOLD) : plainFont);
            repaint();
        }

        /**
         * Wide enough for bold "Again", including the border insets and the text outline.
         * Measured with font metrics so a too-early preferred-size call cannot clip the word.
         */
        private void lockLabelWidth() {
            Font bold = plainFont.deriveFont(Font.BOLD);
            FontMetrics plainFm = getFontMetrics(plainFont);
            FontMetrics boldFm = getFontMetrics(bold);
            int text = plainFm.stringWidth("Abort");
            for (String label : WIDTH_LABELS) {
                FontMetrics fm = "Abort".equals(label) ? plainFm : boldFm;
                text = Math.max(text, fm.stringWidth(label));
            }
            Insets insets = getInsets();
            int chromeX = Math.max(insets.left + insets.right, 24) + 16;
            // As high as its neighbors.
            Dimension fixed = new Dimension(text + chromeX, new JButton("X").getPreferredSize().height);
            setPreferredSize(fixed);
            setMinimumSize(fixed);
            setMaximumSize(fixed);
            revalidate();
        }

        @Override
        protected void paintComponent(Graphics g) {
            fillButton(this, g);
            if (armedLook) {
                paintArmedOutline(g);
            }
            super.paintComponent(g);
        }

        /** Dark edge behind the white label so it stays readable on both armed reds. */
        private void paintArmedOutline(Graphics g) {
            String text = getText();
            if (text == null || text.isEmpty()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setFont(getFont());
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            FontMetrics fm = g2.getFontMetrics();
            Insets insets = getInsets();
            Rectangle view = new Rectangle(
                    insets.left,
                    insets.top,
                    Math.max(0, getWidth() - insets.left - insets.right),
                    Math.max(0, getHeight() - insets.top - insets.bottom));
            Rectangle iconR = new Rectangle();
            Rectangle textR = new Rectangle();
            SwingUtilities.layoutCompoundLabel(
                    this, fm, text, null,
                    getVerticalAlignment(), getHorizontalAlignment(),
                    getVerticalTextPosition(), getHorizontalTextPosition(),
                    view, iconR, textR, 0);
            g2.setColor(ARMED_OUTLINE);
            int baseline = textR.y + fm.getAscent();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dy == 0) {
                        continue;
                    }
                    g2.drawString(text, textR.x + dx, baseline + dy);
                }
            }
            g2.dispose();
        }
    }

    /**
     * Fills its own background so red/purple show under Windows system L&F.
     */
    private static final class MailboxAlertButton extends JButton {
        MailboxAlertButton() {
            setContentAreaFilled(false);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
            setFocusPainted(false);
            setForeground(Color.BLACK);
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        @Override
        protected void paintComponent(Graphics g) {
            fillButton(this, g);
            super.paintComponent(g);
        }
    }

    /** A color of its own for a button that is as large as the ones of Windows, which leave a pixel around them. */
    private static void fillButton(JButton button, Graphics g) {
        g.setColor(button.getBackground());
        g.fillRect(1, 1, button.getWidth() - 2, button.getHeight() - 2);
        g.setColor(BUTTON_LINE);
        g.drawRect(1, 1, button.getWidth() - 3, button.getHeight() - 3);
    }

    /**
     * Link-status chip. Width fits the widest label in the font that label uses.
     * Words are centered. Phasing and listening sweep a bright band once a second.
     * CHO pulses a bright edge once a second. Idle fades toward white once a second.
     */
    private static final class TxChip extends JComponent {
        enum State {
            STANDBY, LISTENING, PHASING, CHO, IDLE, TRAFFIC, ERROR, RQ, SYNC, INACTIVE, DEAD
        }

        static final State[] PREVIEW_STATES = {
                State.STANDBY, State.LISTENING, State.PHASING, State.CHO, State.IDLE, State.TRAFFIC,
                State.ERROR, State.RQ, State.SYNC, State.INACTIVE, State.DEAD
        };

        private static final Font PLAIN = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        private static final Font BOLD = new Font(Font.SANS_SERIF, Font.BOLD, 12);
        private static final int PAD_X = 12;
        private static final int PAD_Y = 4;

        private State state = State.STANDBY;
        private Timer motion;
        private Dimension fixedSize;

        TxChip() {
            setOpaque(false);
            setFont(PLAIN);
        }

        static State stateFor(LinkState.Activity activity) {
            return switch (activity) {
                case STANDBY -> State.STANDBY;
                case LISTENING -> State.LISTENING;
                case PHASING -> State.PHASING;
                case CHANGEOVER -> State.CHO;
                case IDLE -> State.IDLE;
                case TRAFFIC -> State.TRAFFIC;
                case ERROR -> State.ERROR;
                case REQUEST -> State.RQ;
                case SYNC -> State.SYNC;
            };
        }

        void setState(State state) {
            this.state = state == null ? State.STANDBY : state;
            putClientProperty("state", this.state.name());
            setFont(bold(this.state) ? BOLD : PLAIN);
            syncMotion();
            repaint();
        }

        void stopMotion() {
            if (motion != null) {
                motion.stop();
                motion = null;
            }
        }

        private void syncMotion() {
            boolean animate = state == State.LISTENING || state == State.PHASING || state == State.CHO
                    || state == State.IDLE;
            if (!animate) {
                stopMotion();
                return;
            }
            if (motion == null) {
                motion = new Timer(40, e -> repaint());
                motion.start();
            }
        }

        private static boolean bold(State state) {
            return switch (state) {
                case LISTENING, PHASING, CHO, IDLE, TRAFFIC, ERROR, RQ -> true;
                default -> false;
            };
        }

        private String label() {
            return switch (state) {
                case STANDBY -> "STANDBY";
                case LISTENING -> "LISTENING";
                case PHASING -> "PHASING";
                case CHO -> "CHO";
                case IDLE -> "IDLE";
                case TRAFFIC -> "TRAFFIC";
                case ERROR -> "ERROR";
                case RQ -> "RQ";
                case SYNC -> "SYNC";
                case INACTIVE -> "INACTIVE";
                case DEAD -> "DEAD";
            };
        }

        private Color fill() {
            return switch (state) {
                case LISTENING, PHASING -> UiColors.LINK_PHASING;
                case CHO -> UiColors.LINK_CHO;
                case IDLE -> throb(UiColors.LINK_IDLE);
                case TRAFFIC -> UiColors.LINK_TRAFFIC;
                case ERROR -> UiColors.LINK_ERROR;
                case RQ -> UiColors.LINK_RQ;
                default -> null;
            };
        }

        private Dimension fixedSize() {
            if (fixedSize == null) {
                int w = 0;
                int h = 0;
                for (State candidate : State.values()) {
                    Font font = bold(candidate) ? BOLD : PLAIN;
                    FontMetrics fm = getFontMetrics(font);
                    w = Math.max(w, fm.stringWidth(labelFor(candidate)));
                    h = Math.max(h, fm.getHeight());
                }
                fixedSize = new Dimension(w + PAD_X, Math.max(h + PAD_Y, 16));
            }
            return fixedSize;
        }

        private static String labelFor(State candidate) {
            return switch (candidate) {
                case STANDBY -> "STANDBY";
                case LISTENING -> "LISTENING";
                case PHASING -> "PHASING";
                case CHO -> "CHO";
                case IDLE -> "IDLE";
                case TRAFFIC -> "TRAFFIC";
                case ERROR -> "ERROR";
                case RQ -> "RQ";
                case SYNC -> "SYNC";
                case INACTIVE -> "INACTIVE";
                case DEAD -> "DEAD";
            };
        }

        @Override
        public Dimension getPreferredSize() {
            return fixedSize();
        }

        @Override
        public Dimension getMinimumSize() {
            return fixedSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return fixedSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            g2.setClip(new RoundRectangle2D.Float(0, 0, width, height, 4, 4));
            Color fill = fill();
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRect(0, 0, width, height);
                if (state == State.LISTENING || state == State.PHASING) {
                    paintGlint(g2, width, height);
                } else if (state == State.CHO) {
                    paintEdgePulse(g2, width, height);
                }
            }
            g2.setComposite(AlphaComposite.SrcOver);
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            String text = label();
            int x = (width - fm.stringWidth(text)) / 2;
            int y = (height + fm.getAscent() - fm.getDescent()) / 2;
            g2.setColor(Color.BLACK);
            g2.drawString(text, x, y);
            g2.dispose();
        }

        /** Border brightens toward white and back once per second. Fill stays put. */
        private static void paintEdgePulse(Graphics2D g2, int width, int height) {
            float t = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * cyclePhase()));
            float inset = 1.5f;
            g2.setStroke(new BasicStroke(3f));
            g2.setColor(blend(UiColors.LINK_CHO, Color.WHITE, t));
            g2.draw(new RoundRectangle2D.Float(
                    inset, inset, width - inset * 2, height - inset * 2, 4, 4));
        }

        /** Bright band sweeps left to right once per second. */
        private static void paintGlint(Graphics2D g2, int width, int height) {
            int band = Math.max(10, width / 3);
            int x = Math.round((width + band) * cyclePhase()) - band;
            g2.setComposite(AlphaComposite.SrcOver.derive(0.55f));
            g2.setColor(Color.WHITE);
            g2.fillRect(x, 0, band, height);
        }

        /** Fade between {@code base} and white once per second. */
        private static Color throb(Color base) {
            float t = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * cyclePhase()));
            return blend(base, Color.WHITE, t);
        }

        private static float cyclePhase() {
            long period = 1_000_000_000L;
            return (System.nanoTime() % period) / (float) period;
        }

        private static Color blend(Color from, Color to, float t) {
            float u = 1f - t;
            return new Color(
                    Math.round(from.getRed() * u + to.getRed() * t),
                    Math.round(from.getGreen() * u + to.getGreen() * t),
                    Math.round(from.getBlue() * u + to.getBlue() * t));
        }
    }

    /**
     * Four chevrons between the two callsigns. One is lit and steps toward the
     * receiving station: left when IRS, right when ISS.
     */
    private static final class DirectionArrow extends JComponent {
        private static final int CHEVRONS = 4;
        static final int STEP_100_MS = 250;
        static final int STEP_200_MS = 125;
        private static final Color LIT = new Color(0x20, 0x20, 0x20);
        private static final Color DIM = new Color(0xA8, 0xA2, 0x96);

        private boolean towardLocal = true;
        private boolean running;
        private int step;
        private int stepMs = STEP_100_MS;
        private Timer timer;

        /** Twice the speed steps twice as fast. An unknown speed steps as at 100. */
        static int stepMillis(LinkState.Speed speed) {
            return speed == null ? STEP_100_MS : Math.clamp(25_000L / speed.bitsPerSecond(), 60, STEP_100_MS);
        }

        DirectionArrow() {
            setOpaque(false);
        }

        void setTowardLocal(boolean towardLocal) {
            this.towardLocal = towardLocal;
            repaint();
        }

        /** Updates a running chase immediately when the link changes between 100 and 200. */
        void setStepMillis(int stepMs) {
            if (stepMs <= 0 || this.stepMs == stepMs) {
                return;
            }
            this.stepMs = stepMs;
            if (timer != null) {
                timer.setInitialDelay(stepMs);
                timer.setDelay(stepMs);
            }
        }

        /** {@code false} freezes every chevron dim and stops the timer. */
        void setRunning(boolean running) {
            if (this.running == running) {
                repaint();
                return;
            }
            this.running = running;
            if (running) {
                if (timer == null) {
                    timer = new Timer(stepMs, e -> {
                        step = (step + 1) % CHEVRONS;
                        repaint();
                    });
                    timer.start();
                }
            } else {
                stopTimer();
            }
            repaint();
        }

        void stop() {
            running = false;
            stopTimer();
            repaint();
        }

        private void stopTimer() {
            if (timer != null) {
                timer.stop();
                timer = null;
            }
        }

        /** Lit chevron, or {@code -1} when the link is not animating. */
        private int litIndex() {
            if (!running) {
                return -1;
            }
            return towardLocal ? (CHEVRONS - 1 - (step % CHEVRONS)) : (step % CHEVRONS);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(56, 18);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension size = getPreferredSize();
            return new Dimension(size.width, Integer.MAX_VALUE);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int lit = litIndex();
            int slot = Math.max(1, getWidth() / CHEVRONS);
            int midY = getHeight() / 2;
            for (int i = 0; i < CHEVRONS; i++) {
                g2.setColor(i == lit ? LIT : DIM);
                int cx = slot * i + slot / 2;
                paintChevron(g2, cx, midY, towardLocal);
            }
            g2.dispose();
        }

        /** Triangle pointing left (IRS) or right (ISS). */
        private static void paintChevron(Graphics2D g2, int cx, int cy, boolean pointLeft) {
            int reach = 4;
            int halfH = 5;
            int dir = pointLeft ? -1 : 1;
            int tipX = cx + dir * reach;
            int tailX = cx - dir * reach;
            int[] xs = {tipX, tailX, tailX};
            int[] ys = {cy, cy - halfH, cy + halfH};
            g2.fillPolygon(xs, ys, 3);
        }
    }
}
