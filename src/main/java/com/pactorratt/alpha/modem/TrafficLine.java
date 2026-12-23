package com.pactorratt.alpha.modem;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** How a monitor window shows one message: the time, the direction, and the bytes as hex and as text. */
public final class TrafficLine {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private TrafficLine() {
    }

    public static String of(boolean transmit, byte[] message) {
        StringBuilder hex = new StringBuilder(message.length * 3);
        StringBuilder text = new StringBuilder(message.length);
        for (byte b : message) {
            int v = b & 0xFF;
            if (!hex.isEmpty()) {
                hex.append(' ');
            }
            hex.append(String.format("%02X", v));
            text.append(v >= 0x20 && v <= 0x7E ? (char) v : '.');
        }
        return LocalTime.now().format(TIME) + (transmit ? " TX  " : " RX  ") + hex + "  | " + text;
    }
}
