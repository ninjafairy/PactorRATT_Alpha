package com.pactorratt.alpha.serial;

import com.pactorratt.alpha.serial.ComPorts.ComPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The COM ports the user can pick from. */
class ComPortsTest {

    @Test
    void windowsNamesThePort() {
        assertEquals(new ComPort("COM5", "USB Serial Port"), ComPorts.named("COM5", "USB Serial Port (COM5)"));
        assertEquals(new ComPort("COM1", ""), ComPorts.named("COM1", "COM1"));
        assertEquals(new ComPort("COM1", ""), ComPorts.named("COM1", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Intel(R) Active Management Technology - SOL", "Serial Over LAN", "u-blox 7 GPS Receiver",
            "Sierra Wireless NMEA Port", "Sierra Wireless DM Port", "Quectel USB Diagnostics Port"})
    void whatIsNeverAModemIsLeftOut(String name) {
        assertFalse(new ComPort("COM3", name).canBeModem());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Communications Port", "USB Serial Port", "Prolific USB-to-Serial Comm Port", "USB-SERIAL CH340",
            "Silicon Labs CP210x USB to UART Bridge", "Standard Serial over Bluetooth link", "SCS PTC-IIusb"})
    void whatCanBeAModemStays(String name) {
        assertTrue(new ComPort("COM3", name).canBeModem());
    }

    @Test
    void theyAreInTheOrderOfTheirNumbers() {
        List<ComPort> found = Stream.of("COM10", "COM2", "COM1", "COM11").map(name -> new ComPort(name, "")).toList();
        assertEquals(List.of("COM1", "COM2", "COM10", "COM11"), ComPorts.inOrder(found).stream().map(ComPort::name).toList());
    }
}
