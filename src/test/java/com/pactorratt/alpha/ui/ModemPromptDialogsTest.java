package com.pactorratt.alpha.ui;

import com.pactorratt.alpha.modem.ModemDrivers;
import com.pactorratt.alpha.modem.ModemParameter;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a driver's warning is laid out. Swing makes its window as wide as the longest line. */
class ModemPromptDialogsTest {

    private static final int WIDEST = 110;

    @Test
    void shortLinesStayAsTheyAre() {
        String message = "The PTC-II keeps its own settings for these. Those you wrote are in\nC:\\init.ini.\n\nTXDELAY = 40: must be 1 to 31.";
        assertEquals(message, ModemPromptDialogs.wrapped(message));
        assertEquals("", ModemPromptDialogs.wrapped(null));
        // A path can't be cut.
        String path = "C:\\" + "a".repeat(200) + "\\init.ini";
        assertEquals(path, ModemPromptDialogs.wrapped(path));
    }

    /** What the editor says about a setting is also what a refused line of the init file gets. */
    @Test
    void noReasonIsTooWideForTheScreen() {
        for (ModemType type : ModemDrivers.builtIn(() -> null).types()) {
            for (ModemParameter one : type.parameters(Path.of("none"), new OptionValues()).all()) {
                if (one.why() == null) {
                    continue;
                }
                String line = one.key() + " = 1: " + one.why();
                List<String> lines = ModemPromptDialogs.wrapped("In\ninit.ini.\n\n" + line).lines().toList();
                assertEquals(List.of("In", "init.ini.", ""), lines.subList(0, 3));
                assertTrue(lines.stream().allMatch(l -> l.length() <= WIDEST), lines.toString());
                assertTrue(lines.stream().skip(4).allMatch(l -> l.startsWith("    ") && l.charAt(4) != ' '), lines.toString());
                assertEquals(line, String.join(" ", lines.stream().skip(3).map(String::strip).toList()));
            }
        }
    }
}
