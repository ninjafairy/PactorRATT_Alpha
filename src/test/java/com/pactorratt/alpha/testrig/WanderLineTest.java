package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.testrig.WanderScenario.Line;
import org.junit.jupiter.api.Test;

import javax.swing.JTextPane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Finds a line that a TNC broke in two, as PK-232s did on 2027-01-01, but not one that is damaged. */
class WanderLineTest {

    private static final Line SPACE_LOST = new Line("A31",
            "<A31: 9,nljzaTnY,=URg0?=R.OQty4ifDvXd(0tuCeK5t oS1a0az2t71e/jEe8VK0zCF ?GBrY-7ooAT NoNOsjs4tNMyD?nptZa nehtUXaGss :A31>");
    private static final Line IN_A_WORD = new Line("B4",
            "<B4: cn(eYrWodkz.haYepif7-o8yiDJntn79+/ar6n52Gs(t uaPhF-Ze)ubkzacHdb8viP :B4>");

    @Test
    void foundInOnePiece() {
        assertEquals(3, SPACE_LOST.in("K\n\n" + SPACE_LOST.text + "\n", 0));
    }

    @Test
    void foundWhenTheTncBrokeIt() {
        assertTrue(SPACE_LOST.isIn("<A31: 9,nljzaTnY,=URg0?=R.OQty4ifDvXd(0tuCeK5t oS1a0az2t71e/jEe8VK0zCF\n"
                + "?GBrY-7ooAT NoNOsjs4tNMyD?nptZa nehtUXaGss :A31>\n"));
        assertTrue(IN_A_WORD.isIn("<B4: cn(eYrWodkz.haYepif7-o8yiDJntn79+/ar6n52Gs(t uaPhF-Ze)ubkzacHdb8vi\nP :B4>\n"));
    }

    @Test
    void foundInWhatAWindowReports() {
        JTextPane transcript = new JTextPane();
        transcript.setText(IN_A_WORD.text.replace("viP", "vi\nP") + "\n");
        assertTrue(IN_A_WORD.isIn(WindowDriver.text(transcript)));
    }

    @Test
    void notFoundWhenSomethingIsMissing() {
        assertFalse(IN_A_WORD.isIn(IN_A_WORD.text.replace("viP", "vi")));
        assertFalse(IN_A_WORD.isIn(IN_A_WORD.text.replace("(t ua", "(tua")));
        assertFalse(IN_A_WORD.isIn(IN_A_WORD.text.substring(0, 60)));
    }

    @Test
    void foundTwiceWhenItCameTwice() {
        String twice = IN_A_WORD.text + "\n" + IN_A_WORD.text + "\n";
        assertEquals(IN_A_WORD.text.length() + 1, IN_A_WORD.in(twice, IN_A_WORD.in(twice, 0) + 1));
    }
}
