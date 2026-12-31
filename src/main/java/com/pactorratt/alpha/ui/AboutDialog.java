package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.app.BuildInfo;
import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.modem.ModemType;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.stream.Collectors;

public final class AboutDialog {

    private static final String WEBSITE = "https://pactorratt.weebly.com/";
    private static final String DISCORD = "http://discord.gg/TkTw2ZBWcc";
    private static final String ISSUES = "https://github.com/ninjafairy/PactorRATT_Alpha/issues";
    private static final Color LINK = new Color(0x00, 0x3C, 0xC8);
    /** How wide the lists of modems get. */
    private static final int TEXT_WIDTH = 290;

    private AboutDialog() {
    }

    /** @param modems every modem this build can use */
    public static void show(Component parent, List<ModemType> modems) {
        JLabel name = new JLabel("PactorRATT_Alpha");
        name.setFont(Look.bold().deriveFont(18f));
        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setBorder(BorderFactory.createEmptyBorder(6, Look.EDGE, 10, Look.EDGE));
        head.add(name);
        head.add(Box.createVerticalStrut(4));
        head.add(new JLabel("Version " + BuildInfo.displayBuild()));
        head.add(Box.createVerticalStrut(2));
        head.add(new JLabel("Portable Pactor chat (Alpha)"));

        Form facts = new Form(76);
        facts.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        text(facts, "Tested with", names(modems, true));
        String untested = names(modems, false);
        if (!untested.isEmpty()) {
            text(facts, "Untested", untested);
        }
        facts.gap();
        text(facts, "License", "AGPL-3.0");
        text(facts, "Support", AppConfig.SUPPORT_EMAIL);
        facts.gap();
        facts.row("Website", null, link(WEBSITE));
        facts.row("Discord", null, link(DISCORD));
        facts.row("GitHub", null, link(ISSUES));

        JPanel left = new JPanel(new BorderLayout());
        left.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        left.add(head, BorderLayout.NORTH);
        left.add(facts, BorderLayout.CENTER);

        JDialog dialog = new JDialog(Popups.owner(parent), "About PactorRATT_Alpha", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        Popups.lay(dialog, left, Look.button("OK", dialog::dispose));
        BufferedImage logo = Look.logo();
        if (logo != null) {
            JLabel picture = new JLabel(new ImageIcon(logo));
            picture.setVerticalAlignment(SwingConstants.TOP);
            picture.setBorder(BorderFactory.createEmptyBorder(Look.EDGE, 0, 0, Look.EDGE));
            dialog.add(picture, BorderLayout.EAST);
        }
        Look.finish(dialog, parent);
        dialog.setVisible(true);
    }

    private static String names(List<ModemType> modems, boolean tested) {
        return modems.stream().filter(modem -> modem.tested() == tested).map(ModemType::name)
                .collect(Collectors.joining(", "));
    }

    private static void text(Form form, String label, String value) {
        form.row(label, null, Look.wrapped(value, TEXT_WIDTH));
    }

    private static JLabel link(String address) {
        String shown = address.replaceFirst("^https?://", "").replaceFirst("/$", "");
        JLabel link = new JLabel("<html><u>" + shown + "</u></html>");
        link.setForeground(LINK);
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.setToolTipText(address);
        link.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Look.browse(link, address);
            }
        });
        return link;
    }
}
