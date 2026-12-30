package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.AppMode;
import com.pactorratt.alpha.app.BuildInfo;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolTip;
import javax.swing.JTree;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.ToolTipManager;
import javax.swing.WindowConstants;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.IntStream;

public final class MainWindow extends JFrame {

    private static final String NODE_BUDDIES = "Buddies";
    private static final String NODE_HEARD = "Heard";
    private static final String NODE_MENTIONED = "Mentioned";
    private static final String NODE_CONNECT = "Connect";
    /** What Swing adds around the text of a row in the station list. */
    private static final int LABEL_MARGIN = 8;
    private static final String CONNECT_LABEL = "Begin ARQ";
    private static final String LISTEN_LABEL = "FEC/Monitor";
    private static final String LISTEN_TIP = "Opens window for sending and monitoring FEC";
    private static final String CONNECT_TNC_FIRST_TIP = "Connect to TNC first";
    /** Hover text for transmit buttons disabled by TNC → XMIT Inhibit (here and the FEC window). */
    static final String XMIT_INHIBIT_TIP = "XMIT Inhibit is on (TNC menu)";
    private static final int EXIT_DISC_TIMEOUT_SEC = 30;
    private static final String STOPPING = "Stopping…";

    private final AppController app;

    private final JLabel modeLabel = new JLabel();
    private final JLabel tncLabel = new JLabel();
    private static final int MAIN_MIN_WIDTH = 240;
    private JPanel actionRow;
    private JPanel statusRow;
    private final JLabel callingLabel = new JLabel();
    private final JButton cancelCallingButton = new JButton("Cancel");
    private JDialog callingDialog;
    private JLabel callingDialogCall;
    private JButton callingDialogAbort;
    private JLabel callingDialogLongpath;
    private final JTextField callsignField = new JTextField(12);
    private final JButton connectButton = new PassThroughWhenDisabledButton(CONNECT_LABEL);
    private final JToggleButton listenToggle = new PassThroughWhenDisabledToggle(LISTEN_LABEL);
    /** Hit-target while the button is disabled (disabled children do not get mouse events). */
    private final JPanel connectTipWrap = tooltipWrap(connectButton);
    private final JPanel listenTipWrap = tooltipWrap(listenToggle);
    private final List<HoverTip> hoverTips = new ArrayList<>();
    private final Timer tncPulseTimer = new Timer(500, e -> pulseTncOffline());
    private boolean tncPulseBright;
    /** Session-only: call over the long path. Does not persist. */
    private final JCheckBox longpathToggle = new JCheckBox();
    private final JLabel longpathLabel = new JLabel("Longpath?");
    /** The modem's own tools go between its two separators. */
    private final JMenu devTools = new JMenu("Dev Tools");
    private final JLabel mycallLabel = new JLabel();
    private final FrequencyRow frequencyRow;
    private final OnAirStatusRow onAirStatusRow;
    private JMenuItem tncConnectItem;
    private JMenuItem tncDisconnectItem;
    /** Session-only; mirrors {@link AppController#isXmitInhibited()}. */
    private JCheckBoxMenuItem tncXmitInhibitItem;

    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("Stations");
    private final DefaultMutableTreeNode buddiesNode = new DefaultMutableTreeNode(NODE_BUDDIES);
    private final DefaultMutableTreeNode heardNode = new DefaultMutableTreeNode(NODE_HEARD);
    private final DefaultMutableTreeNode mentionedNode = new DefaultMutableTreeNode(NODE_MENTIONED);
    private final DefaultMutableTreeNode connectNode = new DefaultMutableTreeNode(NODE_CONNECT);
    private final DefaultTreeModel treeModel = new DefaultTreeModel(root);
    private final JTree stationTree = new JTree(treeModel) {
        @Override
        public String getToolTipText(MouseEvent event) {
            if (event == null) {
                return null;
            }
            TreePath path = getPathForLocation(event.getX(), event.getY());
            if (path == null || !(path.getLastPathComponent() instanceof DefaultMutableTreeNode node)) {
                return null;
            }
            if (node.getUserObject() instanceof Buddy buddy) {
                return buddy.tooltip();
            }
            return null;
        }
    };

    private boolean suppressListenCallback;
    private boolean suppressExpandPersist;
    /** Session-only; not saved in settings.json. */
    private boolean connectExpanded = true;

    public MainWindow(AppController app) {
        super("PactorRATT_Alpha" + BuildInfo.titleTag());
        this.app = app;
        // Names let a test build find these. Nothing in the program reads them.
        callsignField.setName("callsign");
        longpathToggle.setName("longpath");
        callingLabel.setName("calling");
        frequencyRow = new FrequencyRow(app);
        onAirStatusRow = new OnAirStatusRow(app);
        root.add(buddiesNode);
        root.add(heardNode);
        root.add(mentionedNode);
        tncPulseTimer.setRepeats(true);
        ToolTipManager.sharedInstance().setEnabled(true);
        ToolTipManager.sharedInstance().setInitialDelay(400);
        buildMenu();
        buildUi();
        applyModem();
        loadBuddies();
        refreshMonitorLists();
        applyExpandState();
        refreshConnectionState();
        refreshModeLabel();

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                applyMainMinimumWidth();
            }

            @Override
            public void windowClosing(WindowEvent e) {
                attemptExit();
            }

            @Override
            public void windowDeactivated(WindowEvent e) {
                hideHoverTips();
            }
        });
        WindowPlacement.apply(this, app.config().getWindowMain(),
                WindowPlacement.MAIN_WIDTH, WindowPlacement.MAIN_HEIGHT);
        applyMainMinimumWidth();
    }

    /** Shows what the selected modem can do, and hides what it can't. EDT. */
    public void applyModem() {
        tncXmitInhibitItem.setVisible(app.hasFeature(Feature.XMIT_INHIBIT));
        tncXmitInhibitItem.setToolTipText(
                app.tip("Keep the radio from transmitting", ModemAction.TRANSMIT_INHIBIT, "Not saved."));
        cancelCallingButton.setToolTipText(app.tip("Stop calling", ModemAction.CANCEL_CALL, ""));
        boolean longPath = app.hasFeature(Feature.LONG_PATH);
        longpathLabel.setVisible(longPath);
        longpathToggle.setVisible(longPath);
        longpathToggle.setToolTipText(app.tip("Call over the long path", ModemAction.LONG_PATH_CALL,
                "For this session only. The callsign field doesn't change."));
        listenTipWrap.setVisible(app.hasFeature(Feature.LISTEN) || app.hasFec());
        boolean connectFrames = app.hasFeature(Feature.CONNECT_FRAMES);
        if (connectFrames && connectNode.getParent() == null) {
            treeModel.insertNodeInto(connectNode, root, root.getChildCount());
        } else if (!connectFrames && connectNode.getParent() != null) {
            treeModel.removeNodeFromParent(connectNode);
        }
        applyExpandState();
        fillDevTools();
    }

    public boolean isListenSelected() {
        return listenToggle.isSelected();
    }

    /** Session-only. True to call over the long path. */
    public boolean isLongpathSelected() {
        return longpathToggle.isVisible() && longpathToggle.isSelected();
    }

    public void setListenToggleSilently(boolean selected) {
        suppressListenCallback = true;
        listenToggle.setSelected(selected);
        suppressListenCallback = false;
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        int[] clamped = WindowPlacement.clampWidth(this, x, width, MAIN_MIN_WIDTH);
        super.setBounds(clamped[0], y, clamped[1], height);
    }

    /** Main window cannot be narrowed past the TNC status row. */
    private void applyMainMinimumWidth() {
        WindowPlacement.installMinimumWidth(this, MAIN_MIN_WIDTH, 400, WindowPlacement.MAIN_HEIGHT);
    }

    @Override
    public Dimension getMinimumSize() {
        Dimension min = super.getMinimumSize();
        int height = min == null ? 400 : min.height;
        int width = min == null ? MAIN_MIN_WIDTH : Math.max(MAIN_MIN_WIDTH, min.width);
        return new Dimension(width, height);
    }

    public void refreshConnectionState() {
        boolean connected = app.isTncConnected();
        boolean busy = app.isTncBusy();
        boolean online = connected && !busy;
        if (busy) {
            tncLabel.setText("TNC: connecting…");
            startTncPulse();
        } else if (connected) {
            tncPulseTimer.stop();
            if (app.isXmitInhibited()) {
                tncLabel.setText("<html><font color='" + htmlColor(UiColors.TNC_CONNECTED) + "'>TNC:</font> "
                        + "<font color='" + htmlColor(UiColors.TNC_XMIT_INHIBIT) + "'>XMIT inhib</font></html>");
            } else {
                tncLabel.setText("TNC: connected");
            }
            tncLabel.setForeground(UiColors.TNC_CONNECTED);
        } else {
            tncLabel.setText("TNC: offline");
            startTncPulse();
        }
        String mycall = app.tncMycall();
        if (online && mycall != null && !mycall.isBlank()) {
            mycallLabel.setText("Pactor call: " + mycall);
        } else {
            mycallLabel.setText("Pactor call: connect to tnc");
        }
        connectButton.setEnabled(online && !app.isXmitInhibited());
        listenToggle.setEnabled(online);
        if (tncConnectItem != null) {
            tncConnectItem.setEnabled(!connected && !busy);
        }
        if (tncDisconnectItem != null) {
            tncDisconnectItem.setEnabled(connected || busy);
        }
        if (tncXmitInhibitItem != null) {
            tncXmitInhibitItem.setEnabled(online);
            tncXmitInhibitItem.setSelected(online && app.isXmitInhibited());
        }
    }

    private static String htmlColor(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    private void startTncPulse() {
        if (!tncPulseTimer.isRunning()) {
            tncPulseBright = true;
            tncLabel.setForeground(UiColors.TNC_OFFLINE);
            tncPulseTimer.restart();
        }
    }

    private void pulseTncOffline() {
        tncPulseBright = !tncPulseBright;
        tncLabel.setForeground(tncPulseBright ? UiColors.TNC_OFFLINE : UiColors.TNC_OFFLINE_DIM);
    }

    public void refreshModeLabel() {
        AppMode mode = app.mode();
        modeLabel.setText("Mode: " + mode.displayName());
    }

    /**
     * Show or hide {@code Calling <call>…} plus Cancel in the top status strip.
     * {@code callsign} null/blank hides the row.
     */
    public void setCallingDisplay(String callsign) {
        boolean show = callsign != null && !callsign.isBlank();
        callingLabel.setText(show ? "Calling " + callsign.trim() + "…" : "");
        callingLabel.setVisible(show);
        cancelCallingButton.setVisible(show);
        statusRowRevalidate();
        if (show) {
            showCallingDialog(callsign.trim());
        } else {
            hideCallingDialog();
        }
        setCallStopping(false);
    }

    /** From Cancel until the modem has stopped calling, or can't be made to. */
    public void setCallStopping(boolean stopping) {
        cancelCallingButton.setText(stopping ? STOPPING : "Cancel");
        cancelCallingButton.setEnabled(!stopping);
        if (callingDialogAbort != null) {
            callingDialogAbort.setText(stopping ? STOPPING : "Abort");
            callingDialogAbort.setEnabled(!stopping);
            callingDialog.pack();
        }
        statusRowRevalidate();
    }

    /**
     * {@code <call> no answer} once the modem has given up calling. Cancel is hidden. A link that
     * still comes up opens ARQ.
     * Cleared by {@link #setCallingDisplay}.
     */
    public void setCallNoAnswerDisplay(String callsign) {
        String call = callsign == null ? "" : callsign.trim();
        if (call.isEmpty()) {
            setCallingDisplay(null);
            return;
        }
        callingLabel.setText(call + " no answer");
        callingLabel.setVisible(true);
        cancelCallingButton.setVisible(false);
        hideCallingDialog();
        statusRowRevalidate();
    }

    private void showCallingDialog(String pgCall) {
        boolean longpath = pgCall.startsWith("!");
        String display = longpath ? pgCall.substring(1) : pgCall;
        ensureCallingDialog();
        callingDialogCall.setText("Calling: " + display);
        callingDialogLongpath.setText(longpath ? "Longpath" : " ");
        callingDialogLongpath.setVisible(longpath);
        callingDialog.pack();
        if (!callingDialog.isVisible()) {
            callingDialog.setLocationRelativeTo(this);
            callingDialog.setVisible(true);
        }
    }

    public void hideCallingDialog() {
        JDialog dialog = callingDialog;
        callingDialog = null;
        callingDialogCall = null;
        callingDialogLongpath = null;
        callingDialogAbort = null;
        if (dialog != null) {
            dialog.setVisible(false);
            dialog.dispose();
        }
    }

    private void ensureCallingDialog() {
        if (callingDialog != null) {
            return;
        }
        callingDialog = new JDialog(this, "Calling", false);
        callingDialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        callingDialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                app.cancelOutboundCall();
            }
        });

        callingDialogCall = new JLabel("Calling: ");
        callingDialogCall.setFont(callingDialogCall.getFont().deriveFont(Font.BOLD, 16f));
        callingDialogLongpath = new JLabel("Longpath");
        callingDialogLongpath.setVisible(false);

        JButton abort = new JButton("Abort");
        abort.setToolTipText(app.tip("Stop calling", ModemAction.CANCEL_CALL, ""));
        abort.addActionListener(e -> app.cancelOutboundCall());
        callingDialogAbort = abort;

        JPanel text = new JPanel(new GridLayout(0, 1, 0, 6));
        text.setOpaque(false);
        text.setBorder(BorderFactory.createEmptyBorder(16, 24, 8, 24));
        text.add(callingDialogCall);
        text.add(callingDialogLongpath);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 16, 12, 16));
        buttons.add(abort);

        callingDialog.getContentPane().setBackground(UiColors.PANEL_BG);
        callingDialog.setLayout(new BorderLayout());
        callingDialog.add(text, BorderLayout.CENTER);
        callingDialog.add(buttons, BorderLayout.SOUTH);
        callingDialog.setResizable(false);
    }

    private void statusRowRevalidate() {
        if (callingLabel.getParent() != null) {
            callingLabel.getParent().revalidate();
            callingLabel.getParent().repaint();
        }
    }

    private void buildMenu() {
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("File");
        JMenuItem exit = new JMenuItem("Exit");
        exit.addActionListener(e -> attemptExit());
        file.add(exit);

        JMenu settings = new JMenu("Settings");
        JMenuItem modem = new JMenuItem("Modem…");
        modem.addActionListener(e -> {
            new ModemSettingsDialog(this, app).setVisible(true);
            refreshConnectionState();
        });
        JMenuItem program = new JMenuItem("Program…");
        program.addActionListener(e -> {
            ProgramSettingsDialog dialog = new ProgramSettingsDialog(this, app);
            dialog.setVisible(true);
        });
        JMenuItem resetWindows = new JMenuItem("Reset window locations");
        resetWindows.addActionListener(e -> app.resetWindowLocations());
        settings.add(modem);
        settings.add(program);
        settings.add(resetWindows);

        JMenu tncMenu = new JMenu("TNC");
        tncConnectItem = new JMenuItem("Connect");
        tncConnectItem.addActionListener(e -> app.connectTnc());
        tncDisconnectItem = new JMenuItem("Disconnect");
        tncDisconnectItem.addActionListener(e -> {
            if (app.mayEndLink(this, "Disconnecting the TNC")) {
                app.disconnectTnc();
            }
        });
        tncXmitInhibitItem = new JCheckBoxMenuItem("XMIT Inhibit");
        tncXmitInhibitItem.addActionListener(e -> app.setXmitInhibit(tncXmitInhibitItem.isSelected()));
        tncMenu.add(tncConnectItem);
        tncMenu.add(tncDisconnectItem);
        tncMenu.add(tncXmitInhibitItem);
        tncMenu.addSeparator();

        tncMenu.add(devTools);
        openSubmenuOnHover(bar, tncMenu, devTools);

        JMenu help = new JMenu("Help");
        JMenuItem about = new JMenuItem("About");
        about.addActionListener(e -> AboutDialog.show(this,
                app.modemTypes().stream().map(ModemType::listedName).toList()));
        help.add(about);

        bar.add(file);
        bar.add(settings);
        bar.add(tncMenu);
        bar.add(help);
        setJMenuBar(bar);
    }

    private void fillDevTools() {
        devTools.removeAll();
        addDevTool("Debug settings…", () -> app.openDebugSettings(this));
        devTools.addSeparator();
        addDevTool("Debug Monitor…", app::openDebugMonitor);
        for (ModemTool tool : app.modemType().tools()) {
            addDevTool(tool.name(), () -> app.openTool(tool));
        }
        if (!app.modemType().tested()) {
            addDevTool("Open modem log folder", app::openModemFolder);
        }
        devTools.addSeparator();
        addDevTool("Preview ARQ window", app::openPreviewArqWindow);
        addDevTool("Preview FEC window", app::openPreviewFecWindow);
    }

    private void addDevTool(String name, Runnable open) {
        JMenuItem item = new JMenuItem(name);
        item.addActionListener(e -> open.run());
        devTools.add(item);
    }

    /** Nested menus already hover-open after a delay; this opens Dev Tools immediately. */
    private static void openSubmenuOnHover(JMenuBar bar, JMenu parent, JMenu submenu) {
        submenu.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                MenuSelectionManager.defaultManager().setSelectedPath(new MenuElement[] {
                        bar,
                        parent,
                        parent.getPopupMenu(),
                        submenu,
                        submenu.getPopupMenu()
                });
            }
        });
    }

    private void buildUi() {
        getContentPane().setBackground(UiColors.WINDOW_BG);
        setLayout(new BorderLayout(6, 6));

        JPanel top = new JPanel(new BorderLayout());
        top.setBackground(UiColors.PANEL_BG);
        modeLabel.setFont(modeLabel.getFont().deriveFont(Font.BOLD));
        mycallLabel.setFont(modeLabel.getFont());
        mycallLabel.setText("Pactor call: connect to tnc");
        callingLabel.setVisible(false);
        cancelCallingButton.setVisible(false);
        cancelCallingButton.addActionListener(e -> app.cancelOutboundCall());
        statusRow = new JPanel(new BorderLayout());
        statusRow.setBackground(UiColors.PANEL_BG);
        JPanel statusLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        statusLeft.setOpaque(false);
        statusLeft.add(modeLabel);
        statusLeft.add(callingLabel);
        statusLeft.add(cancelCallingButton);
        JPanel statusRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        statusRight.setOpaque(false);
        statusRight.add(mycallLabel);
        statusRow.add(statusLeft, BorderLayout.WEST);
        statusRow.add(statusRight, BorderLayout.EAST);
        top.add(statusRow, BorderLayout.CENTER);
        top.setBorder(BorderFactory.createEmptyBorder(6, 8, 4, 8));

        stationTree.setRootVisible(false);
        stationTree.setShowsRootHandles(true);
        stationTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        stationTree.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        ToolTipManager.sharedInstance().registerComponent(stationTree);
        DefaultTreeCellRenderer renderer = new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel,
                    boolean expanded, boolean leaf, int row, boolean hasFocus) {
                Component c = super.getTreeCellRendererComponent(
                        tree, value, sel, expanded, leaf, row, hasFocus);
                if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof Buddy buddy) {
                    setText(buddyLabel(buddy, node.getLevel()));
                }
                setFont(tree.getFont());
                return c;
            }
        };
        renderer.setOpenIcon(null);
        renderer.setClosedIcon(null);
        renderer.setLeafIcon(null);
        stationTree.setCellRenderer(renderer);
        stationTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || e.isPopupTrigger()) {
                    return;
                }
                TreePath path = stationTree.getPathForLocation(e.getX(), e.getY());
                if (path == null) {
                    return;
                }
                Object last = path.getLastPathComponent();
                if (!(last instanceof DefaultMutableTreeNode node) || !node.isLeaf()) {
                    return;
                }
                Object parent = node.getParent();
                if (!(parent instanceof DefaultMutableTreeNode parentNode)) {
                    return;
                }
                String category = String.valueOf(parentNode.getUserObject());
                if (!NODE_BUDDIES.equals(category)
                        && !NODE_HEARD.equals(category)
                        && !NODE_MENTIONED.equals(category)
                        && !NODE_CONNECT.equals(category)) {
                    return;
                }
                String call = callOf(node);
                if (call.startsWith("(")) {
                    return; // placeholder text
                }
                callsignField.setText(call);
                app.requestConnect(call);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowStationPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowStationPopup(e);
            }
        });
        stationTree.addTreeExpansionListener(new TreeExpansionListener() {
            @Override
            public void treeExpanded(TreeExpansionEvent event) {
                persistExpandState();
            }

            @Override
            public void treeCollapsed(TreeExpansionEvent event) {
                persistExpandState();
            }
        });

        JScrollPane treeScroll = new JScrollPane(stationTree);
        treeScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                fitBuddies();
            }
        });
        treeScroll.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(4, 8, 4, 8),
                BorderFactory.createTitledBorder("Stations")));

        JPanel bottom = new JPanel(new BorderLayout(4, 4));
        bottom.setBackground(UiColors.PANEL_BG);
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));

        JPanel callRow = leftAlignedRow();
        callRow.add(new JLabel("Callsign:"));
        callsignField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        callsignField.addMouseListener(new MouseAdapter() {
            private void showAddBuddyMenu(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                JPopupMenu menu = new JPopupMenu();
                JMenuItem add = new JMenuItem("Add Buddy");
                String raw = callsignField.getText() == null ? "" : callsignField.getText().trim();
                if (raw.startsWith("!")) {
                    raw = raw.substring(1).trim();
                }
                add.setEnabled(!raw.isEmpty());
                add.addActionListener(ev -> addBuddyFromCallsignBox());
                menu.add(add);
                menu.show(callsignField, e.getX(), e.getY());
            }

            @Override
            public void mousePressed(MouseEvent e) {
                showAddBuddyMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                showAddBuddyMenu(e);
            }
        });
        callRow.add(callsignField);
        longpathToggle.setOpaque(false);
        callRow.add(longpathLabel);
        callRow.add(longpathToggle);

        actionRow = leftAlignedRow();
        actionRow.add(connectTipWrap);
        actionRow.add(listenTipWrap);
        tncLabel.setFont(tncLabel.getFont().deriveFont(Font.BOLD));
        actionRow.add(tncLabel);

        JPanel rows = new JPanel();
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setBackground(UiColors.PANEL_BG);
        rows.add(callRow);
        rows.add(actionRow);
        rows.add(frequencyRow);
        rows.add(onAirStatusRow);

        connectButton.addActionListener(e -> app.requestConnect(callsignField.getText()));
        listenToggle.addActionListener(e -> {
            if (suppressListenCallback) {
                return;
            }
            app.setListenEnabled(listenToggle.isSelected());
            refreshModeLabel();
        });
        installHoverTip(connectButton, this::beginArqTip);
        installHoverTip(connectTipWrap, this::beginArqTip);
        installHoverTip(listenToggle, this::fecMonitorTip);
        installHoverTip(listenTipWrap, this::fecMonitorTip);

        bottom.add(rows, BorderLayout.CENTER);

        add(top, BorderLayout.NORTH);
        add(treeScroll, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
    }

    /**
     * Left-aligned row whose controls share a vertical center.
     * Maximum height stays at the preferred height so the row does not stretch.
     */
    private static JPanel leftAlignedRow() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 4)) {
            @Override
            public Dimension getMaximumSize() {
                Dimension pref = getPreferredSize();
                pref.width = Integer.MAX_VALUE;
                return pref;
            }
        };
        row.setBackground(UiColors.PANEL_BG);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    /** Clear the callsign box, then set {@code value}. EDT. */
    public void populateCallsign(String value) {
        callsignField.setText("");
        callsignField.setText(value == null ? "" : value);
    }

    /** Heard / Mentioned / Connect leaves; most recent first. Double-click still Connects. */
    public void refreshMonitorLists() {
        fillCallBranch(heardNode, app.heardCalls());
        fillCallBranch(mentionedNode, app.mentionedCalls());
        fillCallBranch(connectNode, app.connectCalls());
        SwingUtilities.invokeLater(this::applyExpandState);
    }

    /** Shows the status box while on-air reports are on. */
    public void refreshOnAirStatus() {
        onAirStatusRow.refresh();
        onAirStatusRow.revalidate();
    }

    public void refreshFrequency() {
        frequencyRow.refresh();
    }

    public void refreshBuddies() {
        loadBuddies();
    }

    /** Callsign, name, and as much of the note as fits between the row's indent and the edge of the list. */
    private String buddyLabel(Buddy buddy, int level) {
        int nameWidth = app.config().getBuddyNameWidth();
        int least = Buddy.LABEL_CALL_COLUMNS + nameWidth;
        int width = stationTree.getParent() == null ? 0 : stationTree.getParent().getWidth();
        if (width <= 0 || !(stationTree.getUI() instanceof BasicTreeUI ui)) {
            // Not laid out yet. A long note must not make the window wide.
            return buddy.listLabel(nameWidth, least);
        }
        int room = width - level * (ui.getLeftChildIndent() + ui.getRightChildIndent()) - LABEL_MARGIN;
        FontMetrics metrics = stationTree.getFontMetrics(stationTree.getFont());
        int columns = Math.max(least, room / metrics.charWidth('M'));
        String label = buddy.listLabel(nameWidth, columns);
        // Some letters of other scripts are wider than the rest of the font.
        while (columns > least && metrics.stringWidth(label) > room) {
            columns--;
            label = buddy.listLabel(nameWidth, columns);
        }
        return label;
    }

    /** The tree remembers how wide each row is, so it has to be told when there is more or less room. */
    private void fitBuddies() {
        treeModel.nodesChanged(buddiesNode, IntStream.range(0, buddiesNode.getChildCount()).toArray());
    }

    private void maybeShowStationPopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        TreePath path = stationTree.getPathForLocation(e.getX(), e.getY());
        if (path == null) {
            return;
        }
        stationTree.setSelectionPath(path);
        Object last = path.getLastPathComponent();
        if (!(last instanceof DefaultMutableTreeNode node)) {
            return;
        }
        JPopupMenu menu = stationPopupFor(node);
        if (menu != null) {
            menu.show(stationTree, e.getX(), e.getY());
        }
    }

    private JPopupMenu stationPopupFor(DefaultMutableTreeNode node) {
        String label = String.valueOf(node.getUserObject());
        if (NODE_HEARD.equals(label)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem clear = new JMenuItem("Clear");
            clear.addActionListener(ev -> app.clearHeardList());
            menu.add(clear);
            return menu;
        }
        if (NODE_MENTIONED.equals(label)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem clear = new JMenuItem("Clear");
            clear.addActionListener(ev -> app.clearMentionedList());
            menu.add(clear);
            return menu;
        }
        if (NODE_CONNECT.equals(label)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem clear = new JMenuItem("Clear");
            clear.addActionListener(ev -> app.clearConnectList());
            menu.add(clear);
            return menu;
        }
        if (NODE_BUDDIES.equals(label)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem add = new JMenuItem("Add buddy");
            add.addActionListener(ev -> showAddBuddyDialog());
            menu.add(add);
            return menu;
        }
        Object parent = node.getParent();
        if (!(parent instanceof DefaultMutableTreeNode parentNode) || !node.isLeaf()) {
            return null;
        }
        if (label.startsWith("(")) {
            return null;
        }
        String category = String.valueOf(parentNode.getUserObject());
        if (NODE_HEARD.equals(category)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem addBuddy = new JMenuItem("Move to buddies");
            addBuddy.addActionListener(ev -> showAddBuddyForCall(label));
            JMenuItem clear = new JMenuItem("Clear");
            clear.addActionListener(ev -> app.clearHeardCall(label));
            menu.add(addBuddy);
            menu.add(clear);
            return menu;
        }
        if (NODE_MENTIONED.equals(category)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem addBuddy = new JMenuItem("Move to buddies");
            addBuddy.addActionListener(ev -> showAddBuddyForCall(label));
            JMenuItem clear = new JMenuItem("Clear");
            clear.addActionListener(ev -> app.clearMentionedCall(label));
            menu.add(addBuddy);
            menu.add(clear);
            return menu;
        }
        if (NODE_CONNECT.equals(category)) {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem addBuddy = new JMenuItem("Add buddy");
            addBuddy.addActionListener(ev -> showAddBuddyForCall(label));
            JMenuItem clear = new JMenuItem("Clear");
            clear.addActionListener(ev -> app.clearConnectCall(label));
            menu.add(addBuddy);
            menu.add(clear);
            return menu;
        }
        if (NODE_BUDDIES.equals(category)) {
            JPopupMenu menu = new JPopupMenu();
            String call = callOf(node);
            Buddy buddy = node.getUserObject() instanceof Buddy b ? b : app.findBuddy(call);
            JMenuItem add = new JMenuItem("Add buddy");
            add.addActionListener(ev -> showAddBuddyDialog());
            JMenuItem edit = new JMenuItem("Edit name and note");
            edit.addActionListener(ev -> showAddBuddyDialog(
                    call, buddy == null ? "" : buddy.name(), buddy == null ? "" : buddy.note(), true));
            JMenuItem top = new JMenuItem("Move to top");
            top.addActionListener(ev -> app.moveBuddyToTop(call));
            JMenuItem remove = new JMenuItem("Remove");
            remove.addActionListener(ev -> app.removeBuddy(call));
            menu.add(add);
            menu.add(edit);
            menu.add(top);
            menu.add(remove);
            return menu;
        }
        return null;
    }

    private static String callOf(DefaultMutableTreeNode node) {
        Object user = node.getUserObject();
        if (user instanceof Buddy buddy) {
            return buddy.callsign();
        }
        return String.valueOf(user);
    }

    /** Callsign-box menu. A blank box, or a box that is only {@code !}, does not open the dialog. */
    private void addBuddyFromCallsignBox() {
        String raw = callsignField.getText() == null ? "" : callsignField.getText().trim();
        if (raw.startsWith("!")) {
            raw = raw.substring(1).trim();
        }
        if (raw.isEmpty()) {
            return;
        }
        showAddBuddyForCall(raw);
    }

    /** Opens Add Buddy. An existing callsign locks the callsign and shows its saved name and note. */
    private void showAddBuddyForCall(String call) {
        Buddy existing = app.findBuddy(call);
        if (existing != null) {
            showAddBuddyDialog(existing.callsign(), existing.name(), existing.note(), true);
        } else {
            showAddBuddyDialog(call, "", "", false);
        }
    }

    private void showAddBuddyDialog() {
        showAddBuddyDialog("", "", "", false);
    }

    private void showAddBuddyDialog(String presetCall, String presetName, String presetNote, boolean lockCall) {
        JDialog dialog = new JDialog(this, lockCall ? "Edit buddy" : "Add buddy",
                Dialog.ModalityType.APPLICATION_MODAL);
        JTextField callField = new JTextField(presetCall == null ? "" : presetCall, 16);
        callField.setEditable(!lockCall);
        JTextField nameField = new JTextField(presetName == null ? "" : presetName, 16);
        JTextField noteField = new JTextField(presetNote == null ? "" : presetNote, 40);
        noteField.setCaretPosition(0);
        noteField.setToolTipText("Up to " + Buddy.NOTE_MAX + " characters. Shown after the name.");
        JLabel warning = new JLabel(" ");
        warning.setForeground(new java.awt.Color(160, 0, 0));
        JButton ok = new JButton("OK");
        JButton cancel = new JButton("Cancel");
        ok.addActionListener(e -> {
            String error = app.saveBuddy(callField.getText(), nameField.getText(), noteField.getText());
            if (error != null) {
                warning.setText(error);
                dialog.pack();
                return;
            }
            dialog.dispose();
        });
        cancel.addActionListener(e -> dialog.dispose());
        nameField.addActionListener(e -> noteField.requestFocusInWindow());
        noteField.addActionListener(e -> ok.doClick());
        if (!lockCall) {
            callField.addActionListener(e -> nameField.requestFocusInWindow());
        }

        JPanel form = new JPanel(new GridLayout(0, 1, 0, 6));
        form.setBorder(BorderFactory.createEmptyBorder(12, 12, 8, 12));
        form.add(labeledBuddyRow("Callsign:", callField));
        form.add(labeledBuddyRow("Name:", nameField));
        form.add(labeledBuddyRow("Note:", noteField));
        form.add(warning);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(ok);

        dialog.setLayout(new BorderLayout());
        dialog.add(form, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(ok);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(this);
        JTextField focus = presetCall != null && !presetCall.isBlank() ? nameField : callField;
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                focus.requestFocusInWindow();
            }
        });
        dialog.setVisible(true);
    }

    private static JPanel labeledBuddyRow(String label, JTextField field) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(new JLabel(label), BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private void fillCallBranch(DefaultMutableTreeNode branch, List<String> calls) {
        branch.removeAllChildren();
        if (calls == null || calls.isEmpty()) {
            treeModel.reload(branch);
            return;
        }
        for (String call : calls) {
            branch.add(new DefaultMutableTreeNode(call));
        }
        treeModel.reload(branch);
    }

    private void applyExpandState() {
        AppConfig c = app.config();
        suppressExpandPersist = true;
        setExpanded(buddiesNode, c.isBuddiesExpanded());
        setExpanded(heardNode, c.isHeardExpanded());
        setExpanded(mentionedNode, c.isMentionedExpanded());
        setExpanded(connectNode, connectExpanded);
        suppressExpandPersist = false;
    }

    private void setExpanded(DefaultMutableTreeNode node, boolean expanded) {
        TreePath path = new TreePath(node.getPath());
        if (expanded) {
            stationTree.expandPath(path);
        } else {
            stationTree.collapsePath(path);
        }
    }

    private void persistExpandState() {
        if (suppressExpandPersist) {
            return;
        }
        AppConfig c = app.config();
        c.setBuddiesExpanded(stationTree.isExpanded(new TreePath(buddiesNode.getPath())));
        c.setHeardExpanded(stationTree.isExpanded(new TreePath(heardNode.getPath())));
        c.setMentionedExpanded(stationTree.isExpanded(new TreePath(mentionedNode.getPath())));
        connectExpanded = stationTree.isExpanded(new TreePath(connectNode.getPath()));
    }

    private void loadBuddies() {
        buddiesNode.removeAllChildren();
        try {
            app.configStore().ensureBuddiesFile();
            List<Buddy> buddies = app.configStore().loadBuddyList();
            if (buddies.isEmpty()) {
                buddiesNode.add(new DefaultMutableTreeNode("(no buddies yet)"));
            } else {
                for (Buddy buddy : buddies) {
                    buddiesNode.add(new DefaultMutableTreeNode(buddy));
                }
            }
        } catch (Exception e) {
            buddiesNode.add(new DefaultMutableTreeNode("(failed to read buddies.json)"));
        }
        treeModel.reload(buddiesNode);
        SwingUtilities.invokeLater(this::applyExpandState);
    }

    private void attemptExit() {
        if (!confirmExitWhileSending()) {
            return;
        }
        if (app.hasActiveArq()) {
            if (!confirmExitWhileArq()) {
                return;
            }
        }
        persistExpandState();
        app.config().setWindowMain(WindowPlacement.capture(this));
        tncPulseTimer.stop();
        hideHoverTips();
        app.shutdown();
        dispose();
        System.exit(0);
    }

    /**
     * For a call or FEC that is going out. Stops it first, and says so if that didn't work.
     *
     * @return true to go on with the exit
     */
    private boolean confirmExitWhileSending() {
        String sending = app.sendingWithoutLink();
        if (sending == null) {
            return true;
        }
        if (!agrees(sending + " Stop it and exit?", "Stop and exit")) {
            return false;
        }
        if (app.sendingWithoutLink() == null) {
            // It ended while the question was open, perhaps in a link.
            return true;
        }
        String[] failure = {"The modem hasn't confirmed that it stopped."};
        JDialog waiting = new JDialog(this, "Exit PactorRATT_Alpha", Dialog.ModalityType.APPLICATION_MODAL);
        waiting.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JLabel message = new JLabel("Stopping the transmission…");
        message.setBorder(BorderFactory.createEmptyBorder(16, 24, 8, 24));
        JButton noWait = new JButton("Don't wait");
        noWait.addActionListener(e -> waiting.dispose());
        JPanel buttons = new JPanel();
        buttons.add(noWait);
        waiting.add(message, BorderLayout.CENTER);
        waiting.add(buttons, BorderLayout.SOUTH);
        waiting.pack();
        waiting.setLocationRelativeTo(this);
        app.stopSending(why -> {
            failure[0] = why;
            waiting.dispose();
        });
        waiting.setVisible(true);
        return failure[0] == null || agrees("The radio may still be transmitting.\n" + failure[0]
                + "\nIf you exit now, watch the radio, and switch the modem off if it doesn't stop.", "Exit anyway");
    }

    private boolean agrees(String question, String yes) {
        Object[] options = {yes, "Cancel"};
        return JOptionPane.showOptionDialog(this, question, "Exit PactorRATT_Alpha", JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[1]) == 0;
    }

    /**
     * Modal Abort / Disconnect / Cancel. Disconnect waits for the link to die (30 s,
     * then aborts) before returning true to continue exit.
     * A failed abort leaves this dialog up.
     */
    private boolean confirmExitWhileArq() {
        ConnectionWindow arq = app.activeArqWindow();
        if (arq == null || !arq.isSessionActive()) {
            return true;
        }

        AtomicBoolean proceed = new AtomicBoolean(false);
        AtomicBoolean finished = new AtomicBoolean(false);
        JDialog dialog = new JDialog(this, "Exit PactorRATT_Alpha", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        JLabel message = new JLabel("An ARQ link is active. Abort, disconnect, or cancel exit?");
        JButton abort = new JButton("Abort");
        JButton disconnect = new JButton("Disconnect");
        JButton cancel = new JButton("Cancel");

        Timer[] countdown = new Timer[1];
        Timer[] poll = new Timer[1];
        int[] secondsLeft = {EXIT_DISC_TIMEOUT_SEC};

        Runnable stopWaitTimers = () -> {
            if (countdown[0] != null) {
                countdown[0].stop();
                countdown[0] = null;
            }
            if (poll[0] != null) {
                poll[0].stop();
                poll[0] = null;
            }
        };

        Runnable closeProceed = () -> {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            stopWaitTimers.run();
            proceed.set(true);
            dialog.setVisible(false);
        };

        Runnable closeCancel = () -> {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            stopWaitTimers.run();
            dialog.setVisible(false);
        };

        Runnable abortFailed = () -> {
            abort.setEnabled(true);
            disconnect.setEnabled(true);
            cancel.setEnabled(true);
            disconnect.setText("Disconnect");
        };
        abort.addActionListener(e -> {
            abort.setEnabled(false);
            disconnect.setEnabled(false);
            cancel.setEnabled(false);
            stopWaitTimers.run();
            app.arqAbort(arq, closeProceed, abortFailed);
        });

        disconnect.addActionListener(e -> {
            abort.setEnabled(true);
            disconnect.setEnabled(false);
            cancel.setEnabled(false);
            secondsLeft[0] = EXIT_DISC_TIMEOUT_SEC;
            disconnect.setText("Disconnecting... " + secondsLeft[0]);
            app.beginExitGracefulDisconnect(arq);

            poll[0] = new Timer(200, ev -> {
                if (!app.hasActiveArq()) {
                    closeProceed.run();
                }
            });
            poll[0].start();

            countdown[0] = new Timer(1000, ev -> {
                secondsLeft[0]--;
                if (secondsLeft[0] > 0) {
                    disconnect.setText("Disconnecting... " + secondsLeft[0]);
                    return;
                }
                disconnect.setText("Disconnecting... 0");
                stopWaitTimers.run();
                abort.setEnabled(false);
                app.arqAbort(arq, closeProceed, abortFailed);
            });
            countdown[0].start();
        });

        cancel.addActionListener(e -> closeCancel.run());
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (cancel.isEnabled()) {
                    closeCancel.run();
                }
            }
        });

        JPanel text = new JPanel(new BorderLayout());
        text.setOpaque(false);
        text.setBorder(BorderFactory.createEmptyBorder(16, 24, 8, 24));
        text.add(message, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 16, 12, 16));
        buttons.add(abort);
        buttons.add(disconnect);
        buttons.add(cancel);

        dialog.getContentPane().setBackground(UiColors.PANEL_BG);
        dialog.setLayout(new BorderLayout());
        dialog.add(text, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.setResizable(false);
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
        stopWaitTimers.run();
        dialog.dispose();
        return proceed.get();
    }

    private String beginArqTip() {
        if (connectButton.isEnabled()) {
            return null;
        }
        return app.isXmitInhibited() ? XMIT_INHIBIT_TIP : CONNECT_TNC_FIRST_TIP;
    }

    private String fecMonitorTip() {
        return listenToggle.isEnabled() ? LISTEN_TIP : CONNECT_TNC_FIRST_TIP;
    }

    private void installHoverTip(JComponent host, Supplier<String> text) {
        hoverTips.add(new HoverTip(host, text));
    }

    private void hideHoverTips() {
        for (HoverTip tip : hoverTips) {
            tip.hide();
        }
    }

    private static JPanel tooltipWrap(JComponent child) {
        JPanel wrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        wrap.setOpaque(false);
        wrap.add(child);
        return wrap;
    }

    /**
     * Disabled Swing buttons drop mouse events, so hover never reaches them.
     * Returning false from {@code contains} lets the wrap receive the hover instead.
     */
    private static final class PassThroughWhenDisabledButton extends JButton {
        PassThroughWhenDisabledButton(String text) {
            super(text);
        }

        @Override
        public boolean contains(int x, int y) {
            return isEnabled() && super.contains(x, y);
        }
    }

    private static final class PassThroughWhenDisabledToggle extends JToggleButton {
        PassThroughWhenDisabledToggle(String text) {
            super(text);
        }

        @Override
        public boolean contains(int x, int y) {
            return isEnabled() && super.contains(x, y);
        }
    }

    /** Shows a tooltip on mouse-enter without relying on ToolTipManager mouse delivery. */
    private static final class HoverTip {
        private static final int DELAY_MS = 400;
        private final JComponent host;
        private final Supplier<String> text;
        private final Timer delay;
        private Popup popup;

        HoverTip(JComponent host, Supplier<String> text) {
            this.host = host;
            this.text = text;
            delay = new Timer(DELAY_MS, e -> show());
            delay.setRepeats(false);
            host.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    delay.restart();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hide();
                }
            });
        }

        private void show() {
            hidePopup();
            String t = text.get();
            if (t == null || t.isBlank() || !host.isShowing()) {
                return;
            }
            JToolTip tip = host.createToolTip();
            tip.setTipText(t);
            Point loc = host.getLocationOnScreen();
            popup = PopupFactory.getSharedInstance().getPopup(
                    host, tip, loc.x, loc.y + host.getHeight() + 2);
            popup.show();
        }

        void hide() {
            delay.stop();
            hidePopup();
        }

        private void hidePopup() {
            if (popup != null) {
                popup.hide();
                popup = null;
            }
        }
    }
}
