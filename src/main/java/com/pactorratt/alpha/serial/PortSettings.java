package com.pactorratt.alpha.serial;

/**
 * Which COM port to open, and how.
 *
 * @param parity      {@code NONE}, {@code EVEN} or {@code ODD}
 * @param flowControl {@code NONE}, {@code RTS_CTS} or {@code XON_XOFF}
 */
public record PortSettings(String port, int baud, int dataBits, int stopBits, String parity, String flowControl) {

    /** Such as {@code 9600 8N1}. */
    public String summary() {
        return baud + " " + dataBits + parity.charAt(0) + stopBits;
    }
}
