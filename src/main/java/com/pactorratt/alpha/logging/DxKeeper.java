package com.pactorratt.alpha.logging;

import com.pactorratt.alpha.radio.FrequencyUnit;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Logs a contact to DXKeeper over its local TCP port. {@code docs/DXKeeper_Logging_Integration.md} has
 * the protocol and what a real DXKeeper was seen to do.
 *
 * <p>DXKeeper never confirms. It closes the connection the same way whether it logged the contact or
 * rejected it, and it logs a contact twice if it is sent twice.
 */
public final class DxKeeper {

    public static final String HOST = "127.0.0.1";
    /** DXKeeper's default Base Port, 52000, plus 1. */
    public static final int PORT = 52001;

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int CLOSE_TIMEOUT_MS = 5000;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC);

    public enum Result {
        /** The whole message was delivered. DXKeeper may still have rejected it. */
        SENT,
        /** No connection, so nothing was sent. Sending again is safe. */
        NOT_SENT,
        /** The connection broke after it opened. DXKeeper may have the contact. */
        UNKNOWN
    }

    private DxKeeper() {
    }

    /** The complete message for one contact. Every character is plain ASCII. */
    public static String message(Contact contact) {
        // No DeduceMissing or QueryCallbook: DXKeeper is not asked to look anything up.
        return field("command", "externallog")
                + field("parameters", field("ExternalLogADIF", record(contact)));
    }

    /** The contact as ADIF, in UTC and MHz, ending with {@code <EOR>}. Blank fields are left out. */
    static String record(Contact c) {
        StringBuilder adif = new StringBuilder();
        add(adif, "CALL", c.call().toUpperCase(Locale.ROOT));
        add(adif, "QSO_DATE", DATE.format(c.begin()));
        add(adif, "TIME_ON", TIME.format(c.begin()));
        add(adif, "QSO_DATE_OFF", DATE.format(c.end()));
        add(adif, "TIME_OFF", TIME.format(c.end()));
        add(adif, "FREQ", c.frequency().digits(FrequencyUnit.MHZ));
        add(adif, "BAND", c.band());
        add(adif, "MODE", mode(c.mode()));
        add(adif, "RST_SENT", c.sent());
        add(adif, "RST_RCVD", c.received());
        add(adif, "NAME", c.name());
        add(adif, "QTH", c.qth());
        add(adif, "TX_PWR", c.powerWatts());
        add(adif, "STATION_CALLSIGN", c.stationCall().toUpperCase(Locale.ROOT));
        return adif.append("<EOR>").toString();
    }

    /** DXKeeper's mode list calls Pactor {@code PAC}. */
    private static String mode(String shown) {
        String mode = shown.trim().toUpperCase(Locale.ROOT);
        return mode.equals("PACTOR") ? "PAC" : mode;
    }

    private static void add(StringBuilder adif, String name, String value) {
        String text = ascii(value);
        if (!text.isEmpty()) {
            adif.append(field(name, text));
        }
    }

    static String field(String name, String value) {
        return "<" + name + ":" + value.length() + ">" + value;
    }

    /** Plain ASCII, as ADIF requires: accents dropped, line breaks to spaces, anything else to {@code ?}. */
    static String ascii(String text) {
        String plain = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        StringBuilder out = new StringBuilder();
        plain.codePoints().forEach(c -> {
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                out.append(' ');
            } else {
                out.append(c > 32 && c < 127 ? (char) c : '?');
            }
        });
        return out.toString().trim();
    }

    /**
     * Sends one message. Blocks for up to 8 seconds, so never call it on the EDT. It connects only with a
     * complete message in hand: a connection that sends nothing is reported to jam DXKeeper's port.
     */
    public static Result send(String host, int port, String message) {
        try (Socket socket = new Socket()) {
            try {
                socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            } catch (IOException e) {
                return Result.NOT_SENT;
            }
            socket.setSoTimeout(CLOSE_TIMEOUT_MS);
            socket.getOutputStream().write(message.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            try {
                while (socket.getInputStream().read() >= 0) {
                    // Nothing is expected. Wait for DXKeeper to close.
                }
            } catch (SocketTimeoutException quiet) {
                // Everything was delivered. Silence is normal.
            }
            return Result.SENT;
        } catch (IOException e) {
            return Result.UNKNOWN;
        }
    }
}
