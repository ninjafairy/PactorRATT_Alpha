package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.PortSettings;

import java.io.IOException;
import java.util.function.Function;

/** Records everything that passes through the link it opens. */
final class RigLink extends TestLink {

    private final Function<String, ByteLink> links;
    private final CaptureLog capture;
    private volatile ByteLink link;

    /** @param links makes the link for a port name: a real COM port, or a simulated TNC */
    RigLink(Function<String, ByteLink> links, CaptureLog capture) {
        this.links = links;
        this.capture = capture;
    }

    @Override
    public void open(PortSettings settings) throws IOException {
        ByteLink opened = links.apply(settings.port());
        try {
            opened.open(settings);
        } catch (IOException e) {
            capture.shown("port not opened: " + e.getMessage());
            throw e;
        }
        link = opened;
        capture.shown("port opened: " + settings.summary());
    }

    @Override
    public void close() {
        ByteLink closing = link;
        link = null;
        if (closing != null) {
            closing.close();
            capture.shown("port closed");
        }
    }

    @Override
    public boolean isOpen() {
        ByteLink l = link;
        return l != null && l.isOpen();
    }

    @Override
    public void write(byte[] data) throws IOException {
        ByteLink l = link;
        if (l == null) {
            throw new IOException("Serial port is not open");
        }
        // Before the write, so a fast reply can't be logged ahead of what caused it.
        capture.sent(data);
        try {
            l.write(data);
        } catch (IOException e) {
            capture.shown("write failed: " + e.getMessage());
            throw e;
        }
        tell(true, data, data.length);
    }

    @Override
    public int read(byte[] buf) throws IOException {
        ByteLink l = link;
        if (l == null) {
            return -1;
        }
        int n;
        try {
            n = l.read(buf);
        } catch (IOException e) {
            capture.shown("read failed: " + e.getMessage());
            throw e;
        }
        if (n > 0) {
            capture.received(buf, n);
            tell(false, buf, n);
        }
        return n;
    }

    @Override
    public boolean clearToSend() {
        ByteLink l = link;
        return l == null || l.clearToSend();
    }

    @Override
    public void dataTerminalReady(boolean on) throws IOException {
        ByteLink l = link;
        if (l != null) {
            capture.shown("DTR " + (on ? "on" : "off"));
            l.dataTerminalReady(on);
        }
    }

    @Override
    public String portName() {
        ByteLink l = link;
        return l == null ? "" : l.portName();
    }
}
