package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OwnCalls;
import com.pactorratt.alpha.radio.Callsign;

import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.util.List;

/**
 * The fields for the user's two callsigns, in the settings and in the window at startup.
 *
 * <p>While nobody has entered a Pactor Callsign, it follows the other one, without an SSID and the like. One that was there
 * from the start never changes by itself.
 */
final class CallsignFields {

    static final String CALLSIGN = "Callsign";
    static final String PACTOR_CALLSIGN = "Pactor Callsign";

    final JTextField callsign;
    final JTextField pactor;
    private List<ModemType> modems = List.of();
    private boolean follows;
    private boolean following;

    /** @param modems those the callsigns have to suit: the user's, or all while none has been set up */
    CallsignFields(AppConfig config, List<ModemType> modems) {
        callsign = new JTextField(config.getCallsign(), 14);
        pactor = new JTextField(config.getPactorCallsign(), 14);
        follows = pactor.getText().isBlank();
        pactor.setToolTipText("<html>What other stations see in Pactor. Logs and on-air reports get it without /P and the like."
                + "<br>While it is empty, it is filled in from Callsign as you type.</html>");
        onChange(callsign, this::follow);
        onChange(pactor, () -> {
            if (!following) {
                follows = pactor.getText().isBlank();
            }
        });
        suit(modems);
    }

    /** From now on, the callsigns have to suit these. */
    void suit(List<ModemType> modems) {
        if (modems.equals(this.modems)) {
            return;
        }
        this.modems = modems;
        callsign.setEnabled(modems.stream().anyMatch(modem -> modem.callsignUse() != null));
        callsign.setToolTipText(callsignTip());
        follow();
    }

    private String callsignTip() {
        if (!callsign.isEnabled()) {
            return "The " + modems.getFirst().name() + " only has one callsign, the Pactor Callsign.";
        }
        return modems.size() > 1 ? "For what isn't Pactor, such as packet. Not every modem has it."
                : "<html>" + modems.getFirst().callsignUse().replace("\n", "<br>") + "</html>";
    }

    private void follow() {
        if (follows && callsign.isEnabled()) {
            following = true;
            pactor.setText(Callsign.bare(callsign.getText()));
            following = false;
        }
    }

    private static void onChange(JTextField field, Runnable then) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                then.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                then.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // Only for styles.
            }
        });
    }

    /** The field to put right first, or null. */
    JTextField wrong() {
        if (callsignProblem() != null) {
            return callsign;
        }
        // With neither, the one above, because it fills in the other.
        return typed().pactorProblem(modems) == null ? null
                : callsign.isEnabled() && typed().equals(OwnCalls.onlyPactor("")) ? callsign : pactor;
    }

    /** What is wrong with it, in words for the user. */
    String problem() {
        String problem = callsignProblem();
        return problem != null ? problem : typed().pactorProblem(modems);
    }

    /** Nothing, when the user can't change it. */
    private String callsignProblem() {
        return callsign.isEnabled() ? typed().callsignProblem(modems) : null;
    }

    private OwnCalls typed() {
        return new OwnCalls(callsign.getText(), pactor.getText());
    }

    void save(AppConfig config) {
        config.setCallsign(typed().callsign());
        config.setPactorCallsign(typed().pactor());
    }
}
