package com.pactorratt.alpha.serial;

import com.fazecast.jSerialComm.SerialPort;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The PC's COM ports to pick from, with the names Windows has for them. */
public final class ComPorts {

    /** @param description what Windows calls it, such as {@code USB Serial Port}; may be empty */
    public record ComPort(String name, String description) {

        /** False for one that never is a modem, going by what Windows calls it. */
        public boolean canBeModem() {
            return !NO_MODEM.matcher(description).find();
        }
    }

    /**
     * What is never a modem but has a COM port all the same: remote management in the PC, and the position and service
     * ports of GPS receivers and cellular cards. Bluetooth ports aren't here, because some modems are reached that way.
     */
    private static final Pattern NO_MODEM = Pattern.compile("(?i)active management technology|serial[ -]over[ -]lan|- SOL\\b"
            + "|\\b(?:NMEA|GPS|GNSS)\\b|\\bDM port\\b|\\bdiagnostics?\\b");

    private ComPorts() {
    }

    /** All of them. */
    public static List<ComPort> list() {
        return inOrder(Stream.of(SerialPort.getCommPorts())
                .map(port -> named(port.getSystemPortName(), port.getDescriptivePortName())).toList());
    }

    static List<ComPort> inOrder(List<ComPort> all) {
        // COM10 comes after COM9.
        return all.stream()
                .sorted(Comparator.comparingInt((ComPort port) -> port.name().length()).thenComparing(ComPort::name)).toList();
    }

    /** @param friendly as Windows has it, with the port's name at the end: {@code USB Serial Port (COM5)} */
    static ComPort named(String name, String friendly) {
        String description = friendly == null ? "" : friendly.replace("(" + name + ")", "").strip();
        return new ComPort(name, description.equals(name) ? "" : description);
    }
}
