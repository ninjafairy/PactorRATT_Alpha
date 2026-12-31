package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.app.AppController;
import com.pactorratt.alpha.app.BuildInfo;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.config.Buddy;

import javax.swing.BorderFactory;
import javax.swing.Box;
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
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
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
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.IntStream;

public final class MainWindow extends JFrame {

    private static final String NODE_BUDDIES = "Buddies";
    private static final String NODE_HEARD = "Heard";
    private static final String NODE_MENTIONED = "Mentioned";
    private static final String NODE_CALLED = "Being called";
    /** What Swing adds around the text of a row in the station list. */
    private static final int LABEL_MARGIN = 8;
    private static final String CONNECT_LABEL = "Call (ARQ)";
    private static final String CONNECT_TIP = "Calls the station in Callsign";
    private static final String LISTEN_LABEL = "Monitor (FEC)";
    private static final String LISTEN_TIP = "Opens the FEC window, to listen and to call CQ";
    private static final String CONNECT_MODEM_FIRST_TIP = "Connect to the modem first";
    /** Hover text for transmit buttons disabled by Modem → XMIT Inhibit (here and the FEC window). */
    static final String XMIT_INHIBIT_TIP = "XMIT Inhibit is on (Modem menu)";
    /** The list of stations on the air. Below it are the manuals. */
    private static final String LIVE = "https://stations.pactorratt.com/live";
    private static final int EXIT_DISC_TIMEOUT_SEC = 30;
    private static final String STOPPING = "Stopping…";
    private static final String EXIT_TITLE = "Exit PactorRATT_Alpha";
    private static final int EDGE = 8;
    /** How wide the labels in front of the callsign and the status text are. */
    static final int LABELS = 72;

    private final AppController app;

    private static final int MAIN_MIN_WIDTH = 240;
    private final JPanel statusRow = new JPanel(new BorderLayout());
    private final JPanel statusParts = new JPanel();
    private final JLabel modemLabel = new JLabel();
    /** What {@link #modemLabel} says, and what is left of it in a narrow window. */
    private String modemStatus = "";
    private String shortModemStatus = "";
    private final JLabel modeLabel = new JLabel();
    /** Only there while the modem is offline. */
    private final JButton connectModemButton = new JButton("Connect");
    private final JPanel callingRow = new JPanel(new BorderLayout(6, 0));
    private final JLabel callingLabel = new JLabel();
    private final JButton cancelCallingButton = new JButton("Cancel");
    private JDialog callingDialog;
    private JLabel callingDialogCall;
    private JButton callingDialogAbort;
    private JLabel callingDialogLongpath;
    private final JTextField callsignField = new JTextField(14);
    private final JButton connectButton = new PassThroughWhenDisabledButton(CONNECT_LABEL);
    private final JToggleButton listenToggle = new PassThroughWhenDisabledToggle(LISTEN_LABEL);
    /** Hit-target while the button is disabled (disabled children do not get mouse events). */
    private final JPanel connectTipWrap = tooltipWrap(connectButton);
    private final JPanel listenTipWrap = tooltipWrap(listenToggle);
    private final List<HoverTip> hoverTips = new ArrayList<>();
    private final Timer offlinePulse = new Timer(500, e -> pulseOffline());
    private boolean offlinePulseBright;
    /** Session-only: call over the long path. Does not persist. */
    private final JCheckBox longpathToggle = Form.check("Long path", false);
    /** The modem's own tools go between its two separators. */
    private final JMenu devTools = new JMenu("Dev Tools");
    private final JLabel mycallLabel = new JLabel();
    private final FrequencyRow frequencyRow;
    private final OnAirStatusRow onAirStatusRow;
    private JMenuItem quickStartItem;
    private JMenuItem modemConnectItem;
    private JMenuItem modemDisconnectItem;
    /** Session-only; mirrors {@link AppController#isXmitInhibited()}. */
    private JCheckBoxMenuItem xmitInhibitItem;

    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("Stations");
    private final DefaultMutableTreeNode buddiesNode = new DefaultMutableTreeNode(NODE_BUDDIES);
    private final DefaultMutableTreeNode heardNode = new DefaultMutableTreeNode(NODE_HEARD);
    private final DefaultMutableTreeNode mentionedNode = new DefaultMutableTreeNode(NODE_MENTIONED);
    private final DefaultMutableTreeNode calledNode = new DefaultMutableTreeNode(NODE_CALLED);
    /** The lists that fill themselves. */
    private final Map<DefaultMutableTreeNode, CallList> callLists;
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
    private boolean calledExpanded = true;

    /** How to empty a list of callsigns, and how to take one out. */
    private record CallList(Runnable clear, Consumer<String> remove) {
    }

    public MainWindow(AppController app) {
        super("PactorRATT_Alpha" + BuildInfo.titleTag());
        this.app = app;
        callLists = Map.of(heardNode, new CallList(app::clearHeardList, app::clearHeardCall),
                mentionedNode, new CallList(app::clearMentionedList, app::clearMentionedCall),
                calledNode, new CallList(app::clearConnectList, app::clearConnectCall));
        Look.icon(this);
        // Names let a test build find these. Nothing in the program reads them.
        callsignField.setName("callsign");
        longpathToggle.setName("longpath");
        callingLabel.setName("calling");
        frequencyRow = new FrequencyRow(app);
        onAirStatusRow = new OnAirStatusRow(app);
        root.add(buddiesNode);
        root.add(heardNode);
        root.add(mentionedNode);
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
        xmitInhibitItem.setVisible(app.hasFeature(Feature.XMIT_INHIBIT));
        xmitInhibitItem.setToolTipText(
                app.tip("Keep the radio from transmitting", ModemAction.TRANSMIT_INHIBIT, "Not saved."));
        cancelCallingButton.setToolTipText(app.tip("Stop calling", ModemAction.CANCEL_CALL, ""));
        boolean longPath = app.hasFeature(Feature.LONG_PATH);
        longpathToggle.setVisible(longPath);
        longpathToggle.setToolTipText(app.tip("Call over the long path", ModemAction.LONG_PATH_CALL,
                "For this session only. The callsign field doesn't change."));
        listenTipWrap.setVisible(app.hasFeature(Feature.LISTEN) || app.hasFec());
        boolean connectFrames = app.hasFeature(Feature.CONNECT_FRAMES);
        if (connectFrames && calledNode.getParent() == null) {
            treeModel.insertNodeInto(calledNode, root, root.getChildCount());
        } else if (!connectFrames && calledNode.getParent() != null) {
            treeModel.removeNodeFromParent(calledNode);
        }
        ModemType type = app.modemType();
        quickStartItem.setEnabled(type.quickStart() != null);
        quickStartItem.setToolTipText(type.quickStart() == null ? "There is none for the " + type.name() + " yet." : null);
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

    /** Main window cannot be narrowed past what the status row needs. */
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
        boolean inhibited = app.isXmitInhibited();
        if (busy) {
            showModemStatus("Modem connecting…", "Connecting…");
            startOfflinePulse();
        } else if (connected) {
            offlinePulse.stop();
            showModemStatus(inhibited ? "XMIT Inhibit on" : "Modem connected", inhibited ? "XMIT Inhibit" : "Connected");
            modemLabel.setForeground(inhibited ? UiColors.TNC_XMIT_INHIBIT : UiColors.TNC_CONNECTED);
        } else {
            showModemStatus("Modem offline", "Offline");
            startOfflinePulse();
        }
        modemLabel.setToolTipText(online && inhibited
                ? "The modem is connected but can't transmit. Modem → XMIT Inhibit turns this off." : null);
        String mycall = app.tncMycall();
        mycallLabel.setText(online && mycall != null && !mycall.isBlank() ? mycall : "–");
        connectModemButton.setVisible(!connected && !busy);
        fitStatus();
        connectButton.setEnabled(online && !inhibited);
        listenToggle.setEnabled(online);
        modemConnectItem.setEnabled(!connected && !busy);
        modemDisconnectItem.setEnabled(connected || busy);
        xmitInhibitItem.setEnabled(online);
        xmitInhibitItem.setSelected(online && inhibited);
    }

    private void showModemStatus(String text, String shortText) {
        modemStatus = text;
        shortModemStatus = shortText;
    }

    /** The mode and the callsign have to stay readable, so in a narrow window the first part gives way. */
    private void fitStatus() {
        modemLabel.setText(modemStatus);
        int button = connectModemButton.isVisible() ? connectModemButton.getPreferredSize().width : 0;
        if (statusRow.getWidth() > 0 && statusParts.getPreferredSize().width > statusRow.getWidth() - button) {
            modemLabel.setText(shortModemStatus);
        }
    }

    private void startOfflinePulse() {
        if (!offlinePulse.isRunning()) {
            offlinePulseBright = true;
            modemLabel.setForeground(UiColors.TNC_OFFLINE);
            offlinePulse.restart();
        }
    }

    private void pulseOffline() {
        offlinePulseBright = !offlinePulseBright;
        modemLabel.setForeground(offlinePulseBright ? UiColors.TNC_OFFLINE : UiColors.TNC_OFFLINE_DIM);
    }

    public void refreshModeLabel() {
        modeLabel.setText(app.mode().displayName());
        fitStatus();
    }

    /**
     * Show or hide {@code Calling <call>…} plus Cancel above the station list.
     *
     * @param callsign with a {@code !} in front for the long path. Null or blank hides the row.
     */
    public void setCallingDisplay(String callsign) {
        boolean show = callsign != null && !callsign.isBlank();
        callingLabel.setText(show ? "Calling " + called(callsign) + "…" : "");
        callingRow.setVisible(show);
        cancelCallingButton.setVisible(show);
        if (show) {
            showCallingDialog(callsign.trim());
        } else {
            hideCallingDialog();
        }
        setCallStopping(false);
    }

    private static String called(String callsign) {
        String call = callsign.trim();
        return call.startsWith("!") ? call.substring(1) + ", long path" : call;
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
    }

    /**
     * {@code <call>: no answer} once the modem has given up calling. Cancel is hidden. A link that
     * still comes up opens ARQ.
     * Cleared by {@link #setCallingDisplay}.
     */
    public void setCallNoAnswerDisplay(String callsign) {
        String call = callsign == null ? "" : callsign.trim();
        if (call.isEmpty()) {
            setCallingDisplay(null);
            return;
        }
        callingLabel.setText(called(call) + ": no answer");
        callingRow.setVisible(true);
        cancelCallingButton.setVisible(false);
        hideCallingDialog();
    }

    private void showCallingDialog(String callsign) {
        boolean longpath = callsign.startsWith("!");
        ensureCallingDialog();
        callingDialogCall.setText("Calling " + (longpath ? callsign.substring(1) : callsign));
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

        callingDialogCall = new JLabel();
        callingDialogCall.setFont(Look.bold().deriveFont(16f));
        callingDialogLongpath = new JLabel("Over the long path");
        callingDialogLongpath.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        callingDialogAbort = Look.button("Abort", app::cancelOutboundCall);
        callingDialogAbort.setToolTipText(app.tip("Stop calling", ModemAction.CANCEL_CALL, ""));

        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.setBorder(BorderFactory.createEmptyBorder(16, 24, 4, 24));
        text.add(callingDialogCall);
        text.add(callingDialogLongpath);
        callingDialog.setLayout(new BorderLayout());
        callingDialog.add(text, BorderLayout.CENTER);
        callingDialog.add(Look.buttons(callingDialog, null, callingDialogAbort), BorderLayout.SOUTH);
        callingDialog.setResizable(false);
        Look.icon(callingDialog);
        Look.closeOnEsc(callingDialog);
    }

    private void buildMenu() {
        JMenu file = menu("File", 'F');
        file.add(item("Exit", 'X', this::attemptExit));

        JMenu settings = menu("Settings", 'S');
        settings.add(item("Modem…", 'M', () -> SettingsDialog.open(this, app, SettingsDialog.Page.MODEM)));
        settings.add(item("Program…", 'P', () -> SettingsDialog.open(this, app, SettingsDialog.Page.STATION)));
        settings.add(item("Reset window locations", 'R', app::resetWindowLocations));

        JMenu modem = menu("Modem", 'M');
        modemConnectItem = item("Connect", 'C', app::connectTnc);
        modemDisconnectItem = item("Disconnect", 'D', () -> {
            if (app.mayEndLink(this, "Disconnecting the modem")) {
                app.disconnectTnc();
            }
        });
        xmitInhibitItem = new JCheckBoxMenuItem("XMIT Inhibit");
        xmitInhibitItem.setMnemonic('X');
        xmitInhibitItem.addActionListener(e -> app.setXmitInhibit(xmitInhibitItem.isSelected()));
        modem.add(modemConnectItem);
        modem.add(modemDisconnectItem);
        modem.add(xmitInhibitItem);
        modem.addSeparator();
        devTools.setMnemonic('T');
        modem.add(devTools);

        JMenu help = menu("Help", 'H');
        quickStartItem = item("Quick start", 'Q', () -> Look.browse(this, LIVE + "/" + app.modemType().quickStart()));
        help.add(quickStartItem);
        help.add(item("Operator manual", 'O', () -> Look.browse(this, LIVE + "/operator-manual.pdf")));
        help.add(item("Stations on the air", 'S', () -> Look.browse(this, LIVE)));
        help.addSeparator();
        help.add(item("About", 'A', () -> AboutDialog.show(this, app.modemTypes())));

        JMenuBar bar = new JMenuBar();
        bar.add(file);
        bar.add(settings);
        bar.add(modem);
        bar.add(help);
        openSubmenuOnHover(bar, modem, devTools);
        setJMenuBar(bar);
    }

    /** @param letter opens it with Alt */
    private static JMenu menu(String name, char letter) {
        JMenu menu = new JMenu(name);
        menu.setMnemonic(letter);
        return menu;
    }

    private static JMenuItem item(String name, char letter, Runnable action) {
        JMenuItem item = Look.item(name, action);
        item.setMnemonic(letter);
        return item;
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
        devTools.add(Look.item(name, open));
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
        callingRow.setBorder(BorderFactory.createEmptyBorder(EDGE, EDGE, 0, EDGE));
        callingRow.setVisible(false);
        cancelCallingButton.addActionListener(e -> app.cancelOutboundCall());
        callingRow.add(callingLabel, BorderLayout.CENTER);
        callingRow.add(cancelCallingButton, BorderLayout.EAST);

        buildStationTree();
        JScrollPane treeScroll = new JScrollPane(stationTree);
        treeScroll.setBorder(BorderFactory.createLineBorder(UiColors.LINE));
        treeScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                fitBuddies();
            }
        });
        JPanel stations = new JPanel(new BorderLayout(0, 2));
        stations.setBorder(BorderFactory.createEmptyBorder(6, EDGE, 6, EDGE));
        stations.add(new JLabel("Stations"), BorderLayout.NORTH);
        stations.add(treeScroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setBorder(BorderFactory.createEmptyBorder(0, EDGE, 0, EDGE));
        bottom.add(callRow());
        bottom.add(Box.createVerticalStrut(6));
        bottom.add(actionRow());
        bottom.add(frequencyRow);
        bottom.add(onAirStatusRow);
        bottom.add(Box.createVerticalStrut(6));
        buildStatusRow();
        bottom.add(statusRow);

        setLayout(new BorderLayout());
        add(callingRow, BorderLayout.NORTH);
        add(stations, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        Look.beige(getContentPane());
    }

    private void buildStationTree() {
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
        // For the keyboard. A click also has to work on the station that is already picked.
        stationTree.addTreeSelectionListener(e -> fillInCallsign(e.isAddedPath() ? e.getPath() : null));
        stationTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || e.isPopupTrigger()) {
                    return;
                }
                String call = stationAt(stationTree.getPathForLocation(e.getX(), e.getY()));
                if (call != null) {
                    callsignField.setText(call);
                    app.requestConnect(call);
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                fillInCallsign(stationTree.getPathForLocation(e.getX(), e.getY()));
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
    }

    /** The callsign of the station in this row. Null for a group, for a note such as "(no buddies yet)", and for no row. */
    private static String stationAt(TreePath path) {
        if (path == null || path.getPathCount() < 3
                || !(path.getLastPathComponent() instanceof DefaultMutableTreeNode node)) {
            return null;
        }
        String call = callOf(node);
        return call.startsWith("(") ? null : call;
    }

    private void fillInCallsign(TreePath path) {
        String call = stationAt(path);
        if (call != null) {
            callsignField.setText(call);
        }
    }

    private JPanel callRow() {
        callsignField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        Dimension size = callsignField.getPreferredSize();
        // Six characters. With more, the narrowest window has no room for the names beside it at 100 %.
        callsignField.setMinimumSize(new Dimension(56, size.height));
        callsignField.setMaximumSize(size);
        callsignField.addMouseListener(new MouseAdapter() {
            private void showMenu(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                String typed = callsignField.getText().trim();
                String call = typed.startsWith("!") ? typed.substring(1).trim() : typed;
                JPopupMenu menu = new JPopupMenu();
                JMenuItem buddy = buddyItem(call);
                buddy.setEnabled(!call.isEmpty());
                menu.add(buddy);
                menu.show(callsignField, e.getX(), e.getY());
            }

            @Override
            public void mousePressed(MouseEvent e) {
                showMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                showMenu(e);
            }
        });
        JLabel label = Look.fix(new JLabel("Callsign"), LABELS);
        label.setLabelFor(callsignField);
        JPanel row = leftAlignedRow();
        row.add(label);
        row.add(callsignField);
        row.add(Box.createHorizontalStrut(6));
        row.add(Look.fix(longpathToggle));
        row.add(Box.createHorizontalGlue());
        return row;
    }

    /** Both buttons are as wide as each other. In a narrow window they share the room there is. */
    private JPanel actionRow() {
        JPanel two = new JPanel(new GridLayout(1, 2, 6, 0));
        two.add(connectTipWrap);
        two.add(listenTipWrap);
        int height = two.getPreferredSize().height;
        two.setMinimumSize(new Dimension(160, height));
        two.setPreferredSize(new Dimension(228, height));
        two.setMaximumSize(new Dimension(228, height));
        connectButton.addActionListener(e -> app.requestConnect(callsignField.getText()));
        listenToggle.addActionListener(e -> {
            if (suppressListenCallback) {
                return;
            }
            app.setListenEnabled(listenToggle.isSelected());
            refreshModeLabel();
        });
        installHoverTip(connectButton, this::callTip);
        installHoverTip(connectTipWrap, this::callTip);
        installHoverTip(listenToggle, this::monitorTip);
        installHoverTip(listenTipWrap, this::monitorTip);
        JPanel row = leftAlignedRow();
        row.add(two);
        row.add(Box.createHorizontalGlue());
        return row;
    }

    /** Along the bottom, as in the ARQ and FEC windows. It is always as high as with the button. */
    private void buildStatusRow() {
        for (JLabel part : List.of(modemLabel, modeLabel, mycallLabel)) {
            part.setFont(Look.bold());
        }
        modeLabel.setToolTipText("What the modem is doing: Idle, Listen, FEC or ARQ");
        mycallLabel.setToolTipText("Your callsign in Pactor, as the modem has it");
        connectModemButton.setMargin(new Insets(1, 6, 1, 6));
        connectModemButton.setToolTipText("The same as Modem → Connect");
        connectModemButton.addActionListener(e -> app.connectTnc());
        statusParts.setLayout(new BoxLayout(statusParts, BoxLayout.X_AXIS));
        statusParts.add(Box.createRigidArea(new Dimension(0, connectModemButton.getPreferredSize().height)));
        statusParts.add(modemLabel);
        statusParts.add(Look.line());
        statusParts.add(modeLabel);
        statusParts.add(Look.line());
        statusParts.add(mycallLabel);
        statusParts.add(Box.createHorizontalGlue());
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UiColors.LINE),
                BorderFactory.createEmptyBorder(3, 0, 4, 0)));
        statusRow.add(statusParts, BorderLayout.CENTER);
        statusRow.add(connectModemButton, BorderLayout.EAST);
        statusRow.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                fitStatus();
            }
        });
    }

    /** A row that doesn't get higher when there is more room. */
    private static JPanel leftAlignedRow() {
        JPanel row = new JPanel() {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    /** Clear the callsign box, then set {@code value}. EDT. */
    public void populateCallsign(String value) {
        callsignField.setText("");
        callsignField.setText(value == null ? "" : value);
    }

    /** Heard / Mentioned / Being called leaves; most recent first. */
    public void refreshMonitorLists() {
        fillCallBranch(heardNode, app.heardCalls());
        fillCallBranch(mentionedNode, app.mentionedCalls());
        fillCallBranch(calledNode, app.connectCalls());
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
        int least = Buddy.LABEL_CALL_COLUMNS;
        int width = stationTree.getParent() == null ? 0 : stationTree.getParent().getWidth();
        if (width <= 0 || !(stationTree.getUI() instanceof BasicTreeUI ui)) {
            // Not laid out yet. A long note must not make the window wide.
            return buddy.listLabel(nameWidth, least + nameWidth);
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
        stationMenu(path).show(stationTree, e.getX(), e.getY());
    }

    private JPopupMenu stationMenu(TreePath path) {
        JPopupMenu menu = new JPopupMenu();
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
        if (callLists.get(node) instanceof CallList all) {
            menu.add(Look.item("Clear this list", all.clear()));
            return menu;
        }
        String call = stationAt(path);
        if (call == null) {
            menu.add(Look.item("Add buddy…", this::showAddBuddyDialog));
            return menu;
        }
        JMenuItem callIt = Look.item("Call " + call, () -> app.requestConnect(call));
        callIt.setFont(callIt.getFont().deriveFont(Font.BOLD));
        callIt.setEnabled(connectButton.isEnabled());
        callIt.setToolTipText(callIt.isEnabled() ? null : callTip());
        menu.add(callIt);
        menu.addSeparator();
        menu.add(buddyItem(call));
        if (callLists.get(node.getParent()) instanceof CallList list) {
            menu.add(Look.item("Remove from this list", () -> list.remove().accept(call)));
        } else {
            menu.add(Look.item("Move to top", () -> app.moveBuddyToTop(call)));
            menu.add(Look.item("Remove from buddies", () -> app.removeBuddy(call)));
        }
        return menu;
    }

    private JMenuItem buddyItem(String call) {
        return Look.item(app.findBuddy(call) == null ? "Add to buddies…" : "Edit name and note…", () -> showAddBuddyForCall(call));
    }

    private static String callOf(DefaultMutableTreeNode node) {
        Object user = node.getUserObject();
        if (user instanceof Buddy buddy) {
            return buddy.callsign();
        }
        return String.valueOf(user);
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
        JTextField callField = new JTextField(presetCall == null ? "" : presetCall, 14);
        callField.setEditable(!lockCall);
        JTextField nameField = new JTextField(presetName == null ? "" : presetName, 34);
        JTextField noteField = new JTextField(presetNote == null ? "" : presetNote, 34);
        noteField.setCaretPosition(0);
        JLabel warning = new JLabel();
        warning.setForeground(new Color(160, 0, 0));

        Form form = new Form(64);
        form.row("Callsign", null, callField);
        form.wide("Name", "Shown beside the callsign.", nameField);
        form.wide("Note", "Up to " + Buddy.NOTE_MAX + " characters. Shown after the name.", noteField);
        Form.Row why = form.row("", null, warning);
        why.setVisible(false);
        dialog.setLayout(new BorderLayout());
        dialog.add(form, BorderLayout.CENTER);
        dialog.add(Look.buttons(dialog, null, Look.button("Save", () -> {
            String error = app.saveBuddy(callField.getText(), nameField.getText(), noteField.getText());
            if (error == null) {
                dialog.dispose();
                return;
            }
            warning.setText(error);
            warning.setMaximumSize(warning.getPreferredSize());
            why.setVisible(true);
            dialog.pack();
        }), Look.button("Cancel", dialog::dispose)), BorderLayout.SOUTH);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setResizable(false);
        Look.finish(dialog, this);
        JTextField focus = presetCall != null && !presetCall.isBlank() ? nameField : callField;
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                focus.requestFocusInWindow();
            }
        });
        dialog.setVisible(true);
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
        setExpanded(calledNode, calledExpanded);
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
        calledExpanded = stationTree.isExpanded(new TreePath(calledNode.getPath()));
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
        offlinePulse.stop();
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
        JDialog waiting = new JDialog(this, EXIT_TITLE, Dialog.ModalityType.APPLICATION_MODAL);
        waiting.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        Popups.lay(waiting, Popups.body(Popups.Sign.NOTE, "Stopping the transmission…"),
                Look.button("Don't wait", waiting::dispose));
        Look.finish(waiting, this);
        app.stopSending(why -> {
            failure[0] = why;
            waiting.dispose();
        });
        waiting.setVisible(true);
        return failure[0] == null || agrees("The radio may still be transmitting.\n" + failure[0]
                + "\nIf you exit now, watch the radio, and switch the modem off if it doesn't stop.", "Exit anyway");
    }

    private boolean agrees(String question, String yes) {
        return Popups.ask(this, EXIT_TITLE, question, yes, "Cancel") == 0;
    }

    /**
     * Modal Disconnect / Abort / Cancel. Disconnect waits for the link to die (30 s,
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
        JDialog dialog = new JDialog(this, EXIT_TITLE, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        String question = "An ARQ link is active. Disconnect ends it the normal way, which can take up to "
                + EXIT_DISC_TIMEOUT_SEC + " seconds. Abort cuts it off now.";
        JTextArea message = Popups.text(question);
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
            message.setText(question);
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
            // Otherwise the focus goes to Abort, and Enter would press it.
            dialog.getContentPane().requestFocusInWindow();
            secondsLeft[0] = EXIT_DISC_TIMEOUT_SEC;
            message.setText(disconnecting(secondsLeft[0]));
            app.beginExitGracefulDisconnect(arq);

            poll[0] = new Timer(200, ev -> {
                if (!app.hasActiveArq()) {
                    closeProceed.run();
                }
            });
            poll[0].start();

            countdown[0] = new Timer(1000, ev -> {
                secondsLeft[0]--;
                message.setText(disconnecting(secondsLeft[0]));
                if (secondsLeft[0] > 0) {
                    return;
                }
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

        Popups.lay(dialog, Popups.body(Popups.Sign.WARNING, message), disconnect, abort, cancel);
        dialog.getRootPane().setDefaultButton(cancel);
        Look.finish(dialog, this);
        cancel.requestFocusInWindow();
        dialog.setVisible(true);
        stopWaitTimers.run();
        dialog.dispose();
        return proceed.get();
    }

    private static String disconnecting(int seconds) {
        return "Disconnecting. If the other station doesn't answer, the link is cut off in " + seconds + " seconds.";
    }

    private String callTip() {
        return connectButton.isEnabled() ? CONNECT_TIP : app.isXmitInhibited() ? XMIT_INHIBIT_TIP : CONNECT_MODEM_FIRST_TIP;
    }

    private String monitorTip() {
        return listenToggle.isEnabled() ? LISTEN_TIP : CONNECT_MODEM_FIRST_TIP;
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
        JPanel wrap = new JPanel(new BorderLayout());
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
