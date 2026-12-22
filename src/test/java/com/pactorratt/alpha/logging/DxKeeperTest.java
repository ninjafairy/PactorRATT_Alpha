package com.pactorratt.alpha.logging;

import com.pactorratt.alpha.radio.Frequency;
import com.pactorratt.alpha.radio.FrequencyUnit;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DxKeeperTest {

    private static Contact contact(String name, String qth, String sent, String received, String power) {
        return new Contact("w1aw", name, qth, "Pactor", Frequency.parse("14.0685", FrequencyUnit.MHZ), "20M",
                Instant.parse("2026-12-21T23:50:00Z"), Instant.parse("2026-12-22T00:15:09.900Z"),
                sent, received, power, "N0CALL");
    }

    @Test
    void wholeMessageInUtcAndMhz() {
        String adif = "<CALL:4>W1AW<QSO_DATE:8>20261221<TIME_ON:6>235000<QSO_DATE_OFF:8>20261222<TIME_OFF:6>001509"
                + "<FREQ:7>14.0685<BAND:3>20M<MODE:3>PAC<RST_SENT:3>599<RST_RCVD:3>589<NAME:5>Hiram"
                + "<QTH:9>Newington<TX_PWR:2>50<STATION_CALLSIGN:6>N0CALL<EOR>";
        assertEquals("<command:11>externallog<parameters:251><ExternalLogADIF:230>" + adif,
                DxKeeper.message(contact("Hiram", "Newington", "599", "589", "50")));
    }

    /** A wrong length is what DXKeeper rejects most, so it is checked against the counted text. */
    @Test
    void lengthsCountEverythingAfterThem() {
        String message = DxKeeper.message(contact("José Ñuñez", "Köln\r\nDE", "", "", ""));
        String parameters = message.substring(message.indexOf('>', message.indexOf("<parameters:")) + 1);
        assertTrue(message.contains("<parameters:" + parameters.length() + ">"), message);
        String adif = parameters.substring(parameters.indexOf('>') + 1);
        assertTrue(parameters.startsWith("<ExternalLogADIF:" + adif.length() + ">"), message);
        assertTrue(adif.endsWith("<EOR>"), message);
    }

    @Test
    void blankFieldsAreLeftOutAndNothingIsLookedUp() {
        String message = DxKeeper.message(contact("", " ", "", "", ""));
        for (String absent : new String[] {"<NAME", "<QTH", "<RST_SENT", "<RST_RCVD", "<TX_PWR",
                "DeduceMissing", "QueryCallbook", "Upload"}) {
            assertFalse(message.contains(absent), () -> absent + " in " + message);
        }
    }

    @Test
    void textIsPlainAscii() {
        assertEquals("Jose Nunez", DxKeeper.ascii("José Ñuñez"));
        assertEquals("Koln DE", DxKeeper.ascii("Köln\nDE\t"));
        assertEquals("hi ?", DxKeeper.ascii("hi \uD83D\uDE00"));
        assertEquals("", DxKeeper.ascii(null));
    }

    @Test
    void theDecimalPointAndDigitsIgnoreThePcsRegion() {
        String expected = DxKeeper.message(contact("", "", "", "", "0.5"));
        Locale before = Locale.getDefault();
        try {
            for (String region : new String[] {"de-DE", "ar-EG-u-nu-arab"}) {
                Locale.setDefault(Locale.forLanguageTag(region));
                assertEquals(expected, DxKeeper.message(contact("", "", "", "", "0.5")));
            }
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    void sendsTheWholeMessageInOneConnection() throws Exception {
        String message = DxKeeper.message(contact("Hiram", "", "599", "599", "50"));
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> received = CompletableFuture.supplyAsync(() -> {
                try (Socket socket = server.accept()) {
                    return new String(socket.getInputStream().readNBytes(message.length()), StandardCharsets.US_ASCII);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            assertEquals(DxKeeper.Result.SENT, DxKeeper.send("127.0.0.1", server.getLocalPort(), message));
            assertEquals(message, received.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void aClosedPortSendsNothing() throws IOException {
        int port;
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            port = server.getLocalPort();
        }
        assertEquals(DxKeeper.Result.NOT_SENT, DxKeeper.send("127.0.0.1", port, "x"));
    }

    /** Once it has connected, DXKeeper may have the contact, so it must never be called safe to resend. */
    @Test
    void aBrokenConnectionIsNeverCalledUnsent() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            CompletableFuture<Void> hangUp = CompletableFuture.runAsync(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoLinger(true, 0);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            assertNotEquals(DxKeeper.Result.NOT_SENT,
                    DxKeeper.send("127.0.0.1", server.getLocalPort(), "x".repeat(4_000_000)));
            hangUp.get(5, TimeUnit.SECONDS);
        }
    }
}
