package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.config.AppConfig;

import java.util.Map;

/**
 * Applies firmware fingerprint policy from {@code docs/Compat_Memory_Map.md} and PtRa §11.
 */
final class CompatChecker {

    /** Bits 7 to 5 and 4 to 0 of the fourth byte: a PK-900 has $E3. */
    private static final int PK900 = 0xE3;
    private static final int PK232 = 0xC2;
    private static final int DSP2232 = 0xA3;

    private static final Map<String, String> KNOWN = Map.of(
            "93 03 01 E3", "PK-900 of 1 March 1993",
            "93 03 05 E3", "PK-900 v7.0", // thanks Alan AA6DW
            "95 09 15 E3", "PK-900 v7.1",
            "96 03 07 E3", "PK-900 of 7 March 1996"); // thanks Bob KI7QI

    private CompatChecker() {
    }

    /**
     * @param fingerprint4 four bytes from {@code $0006..$0009} (hardware byte at index 3)
     */
    public static CompatResult evaluate(byte[] fingerprint4) {
        byte[] fp = normalize(fingerprint4);
        String hex = formatHex(fp);

        int product = fp[3] & 0xFF;
        if (product == PK232 || product == DSP2232) {
            return new CompatResult(CompatResult.Disposition.HARD_REFUSE, "Another modem", fp, product == PK232
                    ? "This is a PK-232 (fingerprint " + hex + "). Pick PK-232 under Settings → Modem, then connect."
                    : "This is a DSP-2232 (fingerprint " + hex + "), which PactorRATT can't use yet.");
        }
        String label = KNOWN.get(hex);
        if (label != null) {
            return new CompatResult(CompatResult.Disposition.SUPPORTED, label, fp,
                    "Compatible firmware detected: " + label + " (" + hex + ").");
        }
        return warnContinue(fp, product == PK900 ? "PK-900" : "unknown", hex);
    }

    private static CompatResult warnContinue(byte[] fp, String label, String hex) {
        String detail = label.equals("unknown")
                ? "Unknown modem fingerprint " + hex + "."
                : label + " (fingerprint " + hex + ").";
        String message = detail
                + " You may continue at your own risk. Please email the fingerprint to "
                + AppConfig.SUPPORT_EMAIL + ".";
        return new CompatResult(CompatResult.Disposition.WARN_CONTINUE, label, fp, message);
    }

    private static String formatHex(byte[] fp) {
        StringBuilder sb = new StringBuilder(fp.length * 3 - 1);
        for (int i = 0; i < fp.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%02X", fp[i] & 0xFF));
        }
        return sb.toString();
    }

    private static byte[] normalize(byte[] fingerprint4) {
        if (fingerprint4 == null || fingerprint4.length != 4) {
            throw new IllegalArgumentException("fingerprint must be exactly 4 bytes");
        }
        return fingerprint4.clone();
    }
}
