package com.pactorratt.alpha.modem.pk232;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Host commands the user writes, one on a line: two letters and a value. Also reads {@code config/config.ini}, which
 * had them under {@code [INIT]} until {@link InitFile} replaced it.
 */
final class HostCommandIni {

    public static final String FILE_NAME = "config.ini";
    public static final String SECTION_INIT = "INIT";

    /** Queries / non-ACK commands — skip with a warning. Case-sensitive Host mnemonics. */
    public static final Set<String> BANNED_MNEMONICS = Set.of("OP", "MM", "AE");

    static List<InitLine> parseInitLines(String text) {
        List<InitLine> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        String section = null;
        for (String raw : text.split("\n", -1)) {
            String line = raw.replace("\r", "");
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length() >= 2) {
                section = trimmed.substring(1, trimmed.length() - 1);
                continue;
            }
            if (!SECTION_INIT.equals(section)) {
                continue;
            }
            InitLine parsed = parseCommandLine(trimmed);
            if (parsed != null) {
                out.add(parsed);
            }
        }
        return out;
    }

    /**
     * Two-letter mnemonic; optional payload after spaces. {@code HPN} (already joined) is allowed.
     */
    public static InitLine parseCommandLine(String trimmed) {
        if (trimmed == null || trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() < 2) {
            return InitLine.invalid(trimmed, "INIT line too short (need a 2-character Host mnemonic).");
        }
        String mnemonic = trimmed.substring(0, 2);
        String rest = trimmed.substring(2);
        boolean extraSpaces = false;
        String wire;
        if (rest.isEmpty()) {
            wire = mnemonic;
        } else if (rest.charAt(0) == ' ') {
            int i = 0;
            while (i < rest.length() && rest.charAt(i) == ' ') {
                i++;
            }
            extraSpaces = i > 1;
            wire = mnemonic + rest.substring(i);
        } else {
            wire = trimmed;
        }
        boolean banned = BANNED_MNEMONICS.contains(mnemonic);
        return new InitLine(trimmed, wire, extraSpaces, banned, null);
    }

    public record InitLine(
            String original,
            String wire,
            boolean extraSpaces,
            boolean banned,
            String invalidReason
    ) {
        static InitLine invalid(String original, String reason) {
            return new InitLine(original, "", false, false, reason);
        }

        public boolean invalid() {
            return invalidReason != null;
        }

        public String mnemonic() {
            if (wire != null && wire.length() >= 2) {
                return wire.substring(0, 2);
            }
            if (original != null && original.length() >= 2) {
                return original.substring(0, 2);
            }
            return "";
        }
    }
}
