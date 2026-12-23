package com.pactorratt.alpha.modem;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Modem-specific code stays in that modem's driver. This reads all other source and fails on any line that
 * names a driver's classes, contains its commands, or uses its words, comments included.
 */
class ModemBoundaryTest {

    private static final Path SOURCE = Path.of("src/main/java/com/pactorratt/alpha");

    /** Where each driver's own code lives. A new driver adds its package. */
    private static final List<String> DRIVER_CODE = List.of("modem/pk232/");
    /** The one place outside a driver that names it. */
    private static final String DRIVER_LIST = "modem/ModemDrivers.java";

    /** Commands that can't be taken for anything else, wherever they are in a line. */
    private static final String PK232_COMMANDS =
            "PG|PN|Pt|PD(?:\\d,\\d)?|TC|RC|AG|OP|TL[NY]?|ML|Mf|XO[NY]?|UB ?10|HO[NY]|HP[NY]|GG"
                    + "|EA[NY]|PB[NY]|PH0|WO[NY]";
    /** Ones that can, so only on their own. */
    private static final String PK232_COMMANDS_ALONE = "AE\\d*|MM|IO|HP|AA";

    /** A new driver adds its own commands and words here. */
    private static final List<Pattern> MODEM_ONLY = List.of(
            // A driver's classes.
            Pattern.compile("alpha\\.modem\\.\\w+\\.|\\bHost(?:Session|FrameCodec|Event|CommandIni)\\b"),
            // PK-232 commands, and its control bytes and status codes.
            Pattern.compile("\\b(?:" + PK232_COMMANDS + ")\\b"),
            Pattern.compile("\"(?:" + PK232_COMMANDS_ALONE + ")\"|\\{@code (?:" + PK232_COMMANDS_ALONE + ")\\}"),
            Pattern.compile("\\$[0-5][0-9A-F]\\b|\\$0009|CTRL-[CDZ]|\\(byte\\) 0x(?:04|1A)|= 0x(?:04|1A);|case 0x3"),
            // Words that only mean something on a PK-232.
            Pattern.compile("(?i)host ?mode|pk-?232|pk-?900|\\baea\\b|opmode|ubit|tmail|xmitok|mnemonic|tclear|ptsend|ptconn|ptover"),
            Pattern.compile("\\bHost\\b|\\bACHG\\b|\\bAA\\b|\\bch0\\b|\\bCTL\\b|<C>|\\[INIT\\]"));

    @Test
    void modemCodeIsOnlyInDrivers() throws IOException {
        List<String> problems = new ArrayList<>();
        found().forEach((file, lines) -> problems.add(file + ":\n  " + String.join("\n  ", lines)));
        assertTrue(problems.isEmpty(),
                () -> "Modem-specific lines outside a driver. Move them into it:\n" + String.join("\n", problems));
    }

    @Test
    void theCheckSeesEachKindOfLeak() {
        for (String leak : List.of(
                "import com.pactorratt.alpha.modem.pk232.Pk232ModemDriver;",
                "session.sendCommand(\"TC\", 2000);",
                "return \"PD1,1\";",
                "/** Sends {@code AG}. */",
                "abort.setToolTipText(\"Stop the outbound ARQ call (TC, then RC)\");",
                "session.sendCommand(\"MM\", 250);",
                "private static final byte END = 0x04;",
                "case 0x33 -> State.IDLE;",
                "\"TClear (TC) then ch0 CTRL-Z $1A\"",
                "// OPMODE says ISS")) {
            assertTrue(isModemOnly(leak), leak);
        }
        for (String fine : List.of(
                "import com.pactorratt.alpha.modem.ModemDriver;",
                "modem.close(programExit);",
                "tncLabel.setText(\"TNC: connected\");",
                "static final String HOST = \"127.0.0.1\";",
                "DateTimeFormatter.ofPattern(\"MM-dd-yy\")",
                "new Color(0x33, 0x1A, 0x04)")) {
            assertFalse(isModemOnly(fine), fine);
        }
    }

    private static boolean isModemOnly(String line) {
        return MODEM_ONLY.stream().map(p -> p.matcher(line)).anyMatch(Matcher::find);
    }

    private static Map<String, List<String>> found() throws IOException {
        Map<String, List<String>> found = new TreeMap<>();
        try (Stream<Path> files = Files.walk(SOURCE)) {
            for (Path path : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String file = SOURCE.relativize(path).toString().replace('\\', '/');
                if (file.equals(DRIVER_LIST) || DRIVER_CODE.stream().anyMatch(file::startsWith)) {
                    continue;
                }
                List<String> lines = Files.readAllLines(path);
                for (int i = 0; i < lines.size(); i++) {
                    if (isModemOnly(lines.get(i))) {
                        found.computeIfAbsent(file, f -> new ArrayList<>()).add((i + 1) + ": " + lines.get(i).strip());
                    }
                }
            }
        }
        return found;
    }
}
