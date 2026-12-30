package com.pactorratt.alpha.modem.ptc3usb;

import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.util.DebugLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The modem's own command prompt, before Hostmode and after it. The driver reads the settings here, because Hostmode
 * can't show them, and sets what the user wants, because only here does the modem say when something is wrong.
 */
final class Terminal {

    /** What the modem was doing when it got a return. */
    enum Found {
        /** At the main prompt, so a command goes to the modem. */
        PROMPT,
        /** In a call, a link or FEC that was started at the prompt. What is typed would go out. */
        BUSY,
        /** It said something else, so what is typed could go anywhere. */
        SOMETHING_ELSE,
        /** Off, not there, or in Hostmode. */
        SILENT
    }

    /** The character after it comes with some of the modem's terminal settings only. */
    private static final Pattern PROMPT = Pattern.compile("cmd: \\x01?$");
    private static final String PROMPT_TEXT = "cmd: ";
    /** Of the Packet menu, where another program can have left it. */
    private static final Pattern PACKET_PROMPT = Pattern.compile("pac: \\x01?$");
    /**
     * Nothing can follow these, so there is no need to wait and see: with the character after it, and without the
     * one that comes before it in the terminal modes that have both.
     */
    private static final Pattern PROMPT_END = Pattern.compile("cmd: \\x01$|(?<!\\x04 ?)\\r\\n?cmd: $");
    /** With some settings the modem reports each change of its status, in the middle of anything. */
    private static final Pattern STATUS_NEWS = Pattern.compile("\\x1E[\\x80-\\xFF]");

    /**
     * Asks for the status byte, which comes back after the same character (manual, 6.90). It works in a link too,
     * without being sent to the other station.
     */
    private static final char ASK_STATUS = 0x1E;
    /** The modem may take 150 ms, and Bluetooth adds its own. */
    private static final long STATUS_MS = 500;

    /** To the first character. */
    private static final long SILENT_MS = 1_000;
    /** The sign-on after switching on comes with pauses. */
    private static final long PAUSE_MS = 1_500;
    /** A prompt is the end only if nothing follows. */
    private static final long AFTER_PROMPT_MS = 60;
    private static final long ANSWER_MS = 3_000;

    private final ByteLink port;
    private final DebugLog debugLog;
    private final byte[] buffer = new byte[1024];

    Terminal(ByteLink port, DebugLog debugLog) {
        this.port = port;
        this.debugLog = debugLog;
    }

    /** Presses return, if that is safe. The first may only tell the modem how fast this end talks. */
    Found knock() throws IOException, InterruptedException {
        if (isBusy()) {
            debugLog.info("The modem is on the air, and not in Hostmode");
            return Found.BUSY;
        }
        StringBuilder all = new StringBuilder();
        String line = "";
        for (int i = 0; i < 3; i++) {
            type(line);
            String shown = shown(SILENT_MS, PAUSE_MS, true);
            all.append(shown);
            if (PROMPT.matcher(shown).find()) {
                debugLog.info("The modem is at its prompt");
                return Found.PROMPT;
            }
            line = "";
            if (PACKET_PROMPT.matcher(shown).find()) {
                // A PTC-IIe does no Pactor there, and hears calls again right after this (tried on 2026-12-30).
                debugLog.info("The modem is in its Packet menu. Leaving that");
                line = "QUIT";
            }
            if (i == 1 && all.isEmpty()) {
                return Found.SILENT;
            }
        }
        debugLog.info("No prompt, but: " + readable(all.toString()));
        return Found.SOMETHING_ELSE;
    }

    private boolean isBusy() throws IOException, InterruptedException {
        send(String.valueOf(ASK_STATUS));
        StringBuilder got = new StringBuilder();
        for (long started = System.nanoTime(); System.nanoTime() - started < STATUS_MS * 1_000_000; ) {
            got.append(received());
            int answer = got.lastIndexOf(String.valueOf(ASK_STATUS));
            if (answer >= 0 && answer + 1 < got.length()) {
                return Status.of(new byte[] {(byte) got.charAt(answer + 1)}).busy();
            }
        }
        return false;
    }

    /**
     * Sends a command that shows something, or changes a setting.
     *
     * @return what it showed, without the prompt after it. For the connect text, exactly as it came. Empty when the
     *         prompt only came after another return, which is no reason to give up on the modem: what it hears of
     *         others while it listens can come right behind a prompt.
     * @throws IOException when the prompt didn't come back at all. Nothing more may be typed then.
     */
    String ask(String command) throws IOException, InterruptedException {
        type(command);
        // The connect text is the user's own, so it could have a prompt in it.
        boolean connectText = command.startsWith(ModemSettings.CONNECT_TEXT);
        String shown = shown(ANSWER_MS, PAUSE_MS, !connectText);
        if (!PROMPT.matcher(shown).find()) {
            String asked = connectText ? ModemSettings.CONNECT_TEXT : command;
            debugLog.info(asked + " didn't come back to the prompt"
                    + (connectText ? "" : ", but: " + readable(shown)));
            if (knock() != Found.PROMPT) {
                throw new IOException("The modem didn't come back to its prompt after " + asked + ".");
            }
            return "";
        }
        String answer = shown.substring(0, shown.lastIndexOf(PROMPT_TEXT));
        // Its empty lines count.
        return connectText ? answer : readable(answer);
    }

    /** It takes the modem 0.3 s, and it shows no more than a zero byte then. */
    void enterHostmode() throws IOException, InterruptedException {
        type("JHOST4");
        shown(600, 100, true);
    }

    private void type(String line) throws IOException, InterruptedException {
        send(line + "\r");
    }

    private void send(String text) throws IOException, InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        port.write(text.getBytes(StandardCharsets.US_ASCII));
    }

    /** What has come within a moment; may be empty. */
    private String received() throws IOException {
        int n = port.read(buffer);
        if (n < 0) {
            throw new IOException("The connection to the modem was closed.");
        }
        return new String(buffer, 0, n, StandardCharsets.ISO_8859_1);
    }

    /** What comes, up to a prompt or a pause. @param promptEnds false to make sure that nothing follows a prompt */
    private String shown(long firstMs, long pauseMs, boolean promptEnds) throws IOException {
        String got = "";
        long last = System.nanoTime();
        while (true) {
            String more = received();
            if (!more.isEmpty()) {
                got = STATUS_NEWS.matcher(got + more).replaceAll("");
                last = System.nanoTime();
                if (promptEnds && PROMPT_END.matcher(got).find()) {
                    return got;
                }
            }
            long quiet = (System.nanoTime() - last) / 1_000_000;
            if (quiet >= (got.isEmpty() ? firstMs : PROMPT.matcher(got).find() ? AFTER_PROMPT_MS : pauseMs)) {
                return got;
            }
        }
    }

    /** Lines without the control characters the modem marks its output with. */
    private static String readable(String shown) {
        return shown.replaceAll("[\\x00-\\x09\\x0B\\x0C\\x0E-\\x1F]", "").replaceAll("[\\r\\n]+", "\n").strip();
    }
}
