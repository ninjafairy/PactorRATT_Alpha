package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.config.AppConfig;
import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OwnCalls;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Callsign and Pactor Callsign, as the user fills them in. */
class CallsignFieldsTest {

    private static final ModemDrivers MODEMS = ModemDrivers.builtIn(() -> null);

    private final AppConfig config = new AppConfig();

    private CallsignFields fields(String modem) {
        return new CallsignFields(config, List.of(MODEMS.type(modem)));
    }

    private OwnCalls saved(CallsignFields fields) {
        fields.save(config);
        return config.ownCalls();
    }

    /** The first two are the user's own examples. */
    @ParameterizedTest
    @CsvSource({"AA6DW/AA6DW, AA6DW", "KJ7RBS-7, KJ7RBS", "kj7rbs, KJ7RBS", "AA6DW-1/AA6DW-2, AA6DW", "N7ML/P, N7ML"})
    void thePactorCallsignIsFilledInWithoutTheRest(String typed, String pactor) throws Exception {
        CallsignFields fields = fields("pk900");
        // As when it is typed, and corrected.
        for (int i = 0; i < typed.length(); i++) {
            fields.callsign.getDocument().insertString(i, typed.substring(i, i + 1), null);
        }
        assertEquals(pactor, fields.pactor.getText());
        fields.callsign.setText("");
        assertEquals("", fields.pactor.getText());
        fields.callsign.setText(typed);
        assertEquals(pactor, fields.pactor.getText());
    }

    @Test
    void oneThatIsThereStays() {
        config.setCallsign("N7ML");
        config.setPactorCallsign("N7ML/P");
        CallsignFields fields = fields("pk232");
        fields.callsign.setText("AA6DW-3");
        assertEquals("N7ML/P", fields.pactor.getText());
        assertEquals(new OwnCalls("AA6DW-3", "N7ML/P"), saved(fields));
    }

    @Test
    void whatTheUserTypesInItStays() {
        CallsignFields fields = fields("pk232");
        fields.callsign.setText("KJ7RBS-7");
        fields.pactor.setText("KJ7RBS/P");
        fields.callsign.setText("AA6DW");
        assertEquals("KJ7RBS/P", fields.pactor.getText());
        // Emptied, it is filled in again.
        fields.pactor.setText("");
        assertEquals("", fields.pactor.getText());
        fields.callsign.setText("AA6DW-1");
        assertEquals("AA6DW", fields.pactor.getText());
        assertEquals(new OwnCalls("AA6DW-1", "AA6DW"), saved(fields));
    }

    /** As in a file from which somebody took it. */
    @Test
    void anEmptyOneIsFilledInFromTheSavedCallsign() {
        config.setCallsign("AA6DW/AA6DW");
        assertEquals("AA6DW", fields("pk900").pactor.getText());
    }

    @Test
    void aModemWithOneCallsignOnlyHasThePactorCallsign() {
        config.setCallsign("AA6DW/AA6DW");
        for (ModemType modem : MODEMS.types()) {
            CallsignFields fields = fields(modem.id());
            boolean has = modem.id().startsWith("pk");
            assertEquals(has, fields.callsign.isEnabled(), modem.name());
            assertTrue(fields.callsign.getToolTipText().contains(modem.name()), fields.callsign.getToolTipText());
            assertEquals("AA6DW/AA6DW", fields.callsign.getText());
            assertEquals(has ? "AA6DW" : "", fields.pactor.getText());
        }
        CallsignFields fields = fields("ptc2e");
        assertSame(fields.pactor, fields.wrong());
        fields.pactor.setText("aa6dw");
        assertNull(fields.wrong());
        // For when a PK-900 is used again.
        assertEquals(new OwnCalls("AA6DW/AA6DW", "AA6DW"), saved(fields));
    }

    @Test
    void theOneToPutRightIsNamed() {
        CallsignFields fields = fields("pk232");
        assertSame(fields.callsign, fields.wrong(), "it fills in the other");
        assertEquals("Enter your callsign, such as N0CALL.", fields.problem());
        fields.callsign.setText("AA6DW/AA6DW");
        assertSame(fields.callsign, fields.wrong());
        assertTrue(fields.problem().startsWith("AA6DW/AA6DW can't be your Callsign.\n"), fields.problem());
        fields.callsign.setText("AA6DW");
        assertNull(fields.wrong());
        assertNull(fields.problem());
        fields.pactor.setText("AA6DW/MOBILE");
        assertSame(fields.pactor, fields.wrong());
        assertTrue(fields.problem().startsWith("AA6DW/MOBILE can't be your Pactor Callsign.\n"), fields.problem());
        fields.pactor.setText("");
        assertSame(fields.pactor, fields.wrong());
        // Nothing but Pactor needs the other one.
        fields.pactor.setText("AA6DW");
        fields.callsign.setText("");
        assertNull(fields.wrong());
    }

    /** A new installation: nobody has picked a modem. */
    @Test
    void beforeThereIsAModemAnyCallsignThatOneTakesWillDo() {
        CallsignFields fields = new CallsignFields(config, MODEMS.types());
        assertTrue(fields.callsign.isEnabled());
        assertFalse(fields.callsign.getToolTipText().contains("PK"), fields.callsign.getToolTipText());
        fields.callsign.setText("AA6DW/AA6DW-1");
        assertNull(fields.problem());
        assertEquals(new OwnCalls("AA6DW/AA6DW-1", "AA6DW"), saved(fields));
    }
}
