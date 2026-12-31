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

    /** Where each driver's own code lives: a package of its own below the general API. */
    private static final Pattern DRIVER_CODE = Pattern.compile("modem/[a-z0-9]+/.*");
    /** The one place outside a driver that names it. */
    private static final String DRIVER_LIST = "modem/ModemDrivers.java";

    /** Commands that can't be taken for anything else, wherever they are in a line. */
    private static final String PK232_COMMANDS =
            "PG|PN|Pt|PD(?:\\d,\\d)?|TC|RC|AG|OP|TL[NY]?|ML|Mf|XO[NY]?(?!/XOFF)|UB ?10|HO[NY]|HP[NY]|GG"
                    + "|EA[NY]|PB[NY]|PH0|WO[NY](?!'T)";
    /** Ones that can, so only on their own. */
    private static final String PK232_COMMANDS_ALONE = "AE\\d*|MM|IO|HP|AA";

    /** PTC-II commands. The {@code %} ones only at the start of a string or tag, because of format strings. */
    private static final String PTC2_COMMANDS = "(?:\"|\\{@code )%[A-Z]\\b|#(?:DD?|U)\\b|\\bJHOST\\d?\\b"
            + "|\\b(?:PSKA|FSKA|PSKAMPL|FSKAMPL|MYLEVEL|MAXERR|PTCHN)\\b";

    /** A new driver adds its own commands and words here. */
    private static final List<Pattern> MODEM_ONLY = List.of(
            // A driver's classes. Its package is in small letters; the general API's own types aren't.
            Pattern.compile("alpha\\.modem\\.[a-z]\\w*\\.|\\bHost(?:Session|FrameCodec|Event|CommandIni)\\b"),
            // PK-232 commands, and its control bytes and status codes.
            Pattern.compile("\\b(?:" + PK232_COMMANDS + ")\\b"),
            Pattern.compile("\"(?:" + PK232_COMMANDS_ALONE + ")\"|\\{@code (?:" + PK232_COMMANDS_ALONE + ")\\}"),
            Pattern.compile("\\$[0-5][0-9A-F]\\b|\\$0009|CTRL-[CDZ]|\\(byte\\) 0x(?:04|1A)|= 0x(?:04|1A);|case 0x3"),
            // Words that only mean something on a PK-232.
            Pattern.compile("(?i)host ?mode|pk-?232|pk-?900|\\baea\\b|opmode|ubit|tmail|xmitok|(?<!set)mnemonic|tclear|ptsend|ptconn|ptover"),
            // The same for the PTC-II. Its Hostmode is caught by the words above.
            Pattern.compile(PTC2_COMMANDS),
            Pattern.compile("\\bSCS\\b|(?i)\\bptc|connect-frame:|dirty ?disconnect|p4dragon|\\bdr-7\\d00"),
            // The DXP38's words of two bytes, and HAL's names for things.
            Pattern.compile("\\$80[0-9A-Fa-f]{2}\\b|(?i)dxp-?38|\\bE2005\\b|\\bP-MODE\\b|\\bCLOVER\\b"),
            Pattern.compile("\\bHAL\\b"),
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
                "// OPMODE says ISS",
                "import com.pactorratt.alpha.modem.ptc2.HostLink;",
                "link.command(31, \"%Q\");",
                "return \"#DD\";",
                "/** Sends {@code %I}. */",
                "port.write(\"JHOST4\\r\");",
                "String level = \"PSKAMPL\";",
                "if (model.equals(\"PTC-II\")) {",
                "// The SCS modem says it in words.",
                "return \"DR-7800\".equals(model);",
                "// Only for a P4dragon.",
                "import com.pactorratt.alpha.modem.dxp38.Report;",
                "return \"$8019\";",
                "// The HAL modem calls it something else.",
                "String mode = \"P-MODE standby\";")) {
            assertTrue(isModemOnly(leak), leak);
        }
        for (String fine : List.of(
                "import com.pactorratt.alpha.modem.ModemDriver;",
                "modem.close(programExit);",
                "tncLabel.setText(\"TNC: connected\");",
                "static final String HOST = \"127.0.0.1\";",
                "String.format(\"%d of %S\", a, b);",
                "Color.decode(\"#1A2B3C\")",
                "DateTimeFormatter.ofPattern(\"MM-dd-yy\")",
                "new Color(0x33, 0x1A, 0x04)",
                "menu.setMnemonic('M');",
                "Map.of(\"XON_XOFF\", \"XON/XOFF\")",
                "\"It probably WON'T: Do anything terrible.\"",
                "halfWidth = width / 2;")) {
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
                if (file.equals(DRIVER_LIST) || DRIVER_CODE.matcher(file).matches()) {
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
