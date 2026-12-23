package com.pactorratt.alpha.modem;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Modem-specific code stays in that modem's driver. This reads all other source and counts the lines
 * that name a driver's classes, contain its commands, or use its words, comments included.
 *
 * <p>{@code modem-boundary-allowed.txt} lists how many such lines each file still has from before
 * there were drivers. A number may only go down, and has to be lowered when it does. When the file is
 * empty, the move is finished.
 */
class ModemBoundaryTest {

    private static final Path SOURCE = Path.of("src/main/java/com/pactorratt/alpha");
    private static final Path ALLOWED = Path.of("src/test/resources/modem-boundary-allowed.txt");
    private static final Path ACTUAL = Path.of("target/modem-boundary-actual.txt");

    /** Where a driver's own code lives. {@code hostmode} is the PK-232's until it moves into its driver. */
    private static final List<String> DRIVER_CODE = List.of("modem/pk232/", "hostmode/");
    /** The one place outside a driver that names it. */
    private static final String DRIVER_LIST = "modem/ModemDrivers.java";

    private static final String PK232_COMMANDS =
            "PG|PN|Pt|PD(?:\\d,\\d)?|TC|RC|AG|OP|TL[NY]?|ML|Mf|XO[NY]?|UB10.*|AE\\d*|MM|IO|HO[NY]|HP[NY]?|GG"
                    + "|EA[NY]|PB[NY]|PH0|WO[NY]|AA";

    /** A new driver adds its own commands and words here. */
    private static final List<Pattern> MODEM_ONLY = List.of(
            // A driver's classes.
            Pattern.compile("alpha\\.hostmode|alpha\\.modem\\.\\w+\\.|\\bHost(?:Session|FrameCodec|Event|CommandIni)\\b"),
            // PK-232 commands, as a string or in a comment, and its control bytes and status codes.
            Pattern.compile("\"(?:" + PK232_COMMANDS + ")\"|\\{@code (?:" + PK232_COMMANDS + ")\\}"),
            Pattern.compile("\\$[0-5][0-9A-F]\\b|\\$0009|CTRL-[CDZ]|\\(byte\\) 0x(?:04|1A)|= 0x(?:04|1A);|case 0x3"),
            // Words that only mean something on a PK-232.
            Pattern.compile("(?i)pk-?232|pk-?900|\\baea\\b|opmode|ubit|tmail|xmitok|mnemonic|tclear|ptsend|ptconn|ptover"),
            Pattern.compile("\\bHost\\b|\\bACHG\\b|\\bAA\\b|\\bch0\\b|\\bCTL\\b|<C>|\\[INIT\\]"));

    @Test
    void modemCodeIsOnlyInDrivers() throws IOException {
        Map<String, List<String>> found = found();
        Map<String, Integer> allowed = allowed();
        StringBuilder actual = new StringBuilder();
        found.forEach((file, lines) -> actual.append(lines.size()).append(' ').append(file).append('\n'));
        Files.createDirectories(ACTUAL.getParent());
        Files.writeString(ACTUAL, actual, StandardCharsets.UTF_8);

        List<String> problems = new ArrayList<>();
        found.forEach((file, lines) -> {
            int limit = allowed.getOrDefault(file, 0);
            if (lines.size() > limit) {
                problems.add(file + " has " + lines.size() + " modem-specific lines, up from " + limit
                        + ". Move the new one into the driver:\n  " + String.join("\n  ", lines));
            }
        });
        allowed.forEach((file, limit) -> {
            int now = found.getOrDefault(file, List.of()).size();
            if (now < limit) {
                problems.add(file + " is down from " + limit + " to " + now + ". Lower it in " + ALLOWED
                        + " (the new list is in " + ACTUAL + ").");
            }
        });
        if (!problems.isEmpty()) {
            fail(String.join("\n", problems));
        }
    }

    @Test
    void theCheckSeesEachKindOfLeak() {
        for (String leak : List.of(
                "import com.pactorratt.alpha.hostmode.OpmodeParser;",
                "import com.pactorratt.alpha.modem.pk232.Pk232ModemDriver;",
                "session.sendCommand(\"TC\", 2000);",
                "return \"PD1,1\";",
                "/** Sends {@code AG}. */",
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

    private static Map<String, Integer> allowed() throws IOException {
        Map<String, Integer> allowed = new TreeMap<>();
        for (String line : Files.readAllLines(ALLOWED)) {
            if (!line.isBlank() && !line.startsWith("#")) {
                String[] part = line.split(" ", 2);
                allowed.put(part[1], Integer.parseInt(part[0]));
            }
        }
        return allowed;
    }
}
