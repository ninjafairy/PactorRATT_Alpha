package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.modem.ToolHost;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.io.IOException;

/**
 * The PD bug check as a tool ({@link PdBug}). A clear result replaces the one saved for this firmware.
 *
 * <p>Closing the window doesn't stop a transmission. The check stays busy until it is over, and its result
 * isn't shown in a window opened meanwhile. All on the event thread, except where it says otherwise.
 */
final class PdBugCheck {

    private static final String READY = "Ready";

    /** What the running check is doing, or {@link #READY}. */
    private String step = READY;
    /** The open window, or null. */
    private PdBugCheckWindow window;
    /** The window this run belongs to was closed. */
    private boolean abandoned;

    JFrame open(ToolHost host) {
        PdBugCheckWindow[] made = new PdBugCheckWindow[1];
        made[0] = new PdBugCheckWindow(() -> start(host), () -> closed(made[0]));
        window = made[0];
        if (busy()) {
            window.holdForInProgress(step);
        }
        return window;
    }

    private boolean busy() {
        return !step.equals(READY);
    }

    private void closed(PdBugCheckWindow which) {
        if (window == which) {
            window = null;
        }
        abandoned = busy();
    }

    /** Works during a link or while listening too, and doesn't put the TNC back in Listen afterwards. */
    private void start(ToolHost host) {
        if (busy() || window == null) {
            return;
        }
        if (!host.connected() || !(host.modem() instanceof Pk232ModemDriver tnc) || !tnc.isOpen()) {
            window.noteNotConnected();
            return;
        }
        String text = PdBug.text();
        step = "Sending " + PdBug.COMMAND + "\u2026";
        abandoned = false;
        window.beginRun(text);
        Thread worker = new Thread(() -> check(tnc, text), "pd-bug-check");
        worker.setDaemon(true);
        worker.start();
    }

    /** Not on the event thread. */
    private void check(Pk232ModemDriver tnc, String text) {
        try {
            long ms = tnc.timePdCheck(text, doing -> SwingUtilities.invokeLater(() -> show(doing)));
            PdBug.Verdict verdict = PdBug.verdict(ms);
            tnc.learned(verdict);
            SwingUtilities.invokeLater(() -> finished(verdict, ms));
        } catch (IOException e) {
            SwingUtilities.invokeLater(() -> failed(Pk232ModemDriver.reason(e)));
        } catch (InterruptedException e) {
            SwingUtilities.invokeLater(() -> failed("PD bug check interrupted."));
        }
    }

    private void show(String doing) {
        step = doing;
        if (window != null && !abandoned) {
            window.setStatus(doing);
        }
    }

    private void finished(PdBug.Verdict verdict, long ms) {
        step = READY;
        if (window == null) {
            return;
        }
        if (abandoned) {
            window.releaseAfterDroppedWatch();
            return;
        }
        switch (verdict) {
            case BUG -> window.showVerdict("BUG PRESENT", Color.RED, ms);
            case OK -> window.showVerdict("PD OK", new Color(0x00, 0x80, 0x00), ms);
            case UNCLEAR -> window.showVerdict("Unexpected Runtime", Color.BLUE, ms);
        }
    }

    private void failed(String why) {
        step = READY;
        if (window != null) {
            window.showFailure(why);
        }
    }
}
