package com.pactorratt.alpha.serial;

import com.pactorratt.alpha.config.AppConfig;

import java.io.IOException;

/**
 * Raw bytes to and from a modem, with no protocol knowledge. {@link SerialPortService} is the real
 * COM port. Tests and test builds supply their own to record or simulate the traffic.
 */
public interface ByteLink {

    /** Opens the link from {@code config}, closing it first if it is open. */
    void open(AppConfig config) throws IOException;

    void close();

    /** Never blocks. */
    boolean isOpen();

    /** Returns once every byte is handed over, or throws. */
    void write(byte[] data) throws IOException;

    /**
     * Waits briefly for bytes.
     *
     * @return how many were read into {@code buf}, 0 when none came in time, or -1 when closed
     */
    int read(byte[] buf) throws IOException;

    String portName();

    void addByteListener(SerialByteListener listener);

    void removeByteListener(SerialByteListener listener);
}
