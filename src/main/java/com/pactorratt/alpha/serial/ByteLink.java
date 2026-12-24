package com.pactorratt.alpha.serial;

import java.io.IOException;

/**
 * Raw bytes to and from a modem, with no protocol knowledge. {@link SerialPortService} is the real
 * COM port. Tests and test builds supply their own to record or simulate the traffic.
 */
public interface ByteLink {

    /** Opens the link, closing it first if it is open. */
    void open(PortSettings settings) throws IOException;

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

    /**
     * What the other end says with its CTS line: false while it can't take more. True on a link that has no such line.
     * A USB adapter tells the change some 20 ms late, and can hold what was written meanwhile. Never blocks.
     */
    default boolean clearToSend() {
        return true;
    }

    /** Sets the DTR line, which is on once the port is open. Does nothing on a link that has none. */
    default void dataTerminalReady(boolean on) throws IOException {
    }

    String portName();

    void addByteListener(SerialByteListener listener);

    void removeByteListener(SerialByteListener listener);
}
