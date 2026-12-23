package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * A fake port for unit tests. Records what the program writes and plays back whatever the script
 * answers. Bytes can also be pushed at any time with {@link #receive}.
 */
final class ScriptedLink extends TestLink {

    private final LinkedBlockingQueue<byte[]> inbound = new LinkedBlockingQueue<>();
    private final List<byte[]> written = new ArrayList<>();
    private final Function<byte[], byte[]> script;
    private volatile boolean open;
    private volatile String failure;
    private volatile int holdMs;

    /** @param script the reply to each write, or null for no reply */
    ScriptedLink(Function<byte[], byte[]> script) {
        this.script = script;
    }

    /** Answers a Host command such as {@code TC} with an OK. */
    static byte[] ack(byte[] write) {
        return HostFrameCodec.encodeBlock(HostFrameCodec.CTL_GLOBAL, new byte[] {write[2], write[3], 0});
    }

    void receive(byte[] bytes) {
        inbound.add(bytes);
    }

    /** The next read fails, as when a USB adapter is unplugged. */
    void unplug(String message) {
        failure = message;
    }

    /** Starts {@link #written} over. */
    synchronized void forget() {
        written.clear();
    }

    /** The next reply comes this much later. */
    void holdNext(int ms) {
        holdMs = ms;
    }

    synchronized List<byte[]> written() {
        return new ArrayList<>(written);
    }

    @Override
    public void open(PortSettings settings) {
        open = true;
    }

    @Override
    public void close() {
        open = false;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void write(byte[] data) throws IOException {
        if (!open) {
            throw new IOException("Not open");
        }
        synchronized (this) {
            written.add(data.clone());
        }
        tell(true, data, data.length);
        byte[] reply = script.apply(data);
        int hold = holdMs;
        holdMs = 0;
        if (reply != null && hold > 0) {
            Thread.startVirtualThread(() -> {
                try {
                    Thread.sleep(hold);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                inbound.add(reply);
            });
        } else if (reply != null) {
            inbound.add(reply);
        }
    }

    @Override
    public int read(byte[] buf) throws IOException {
        if (!open) {
            return -1;
        }
        if (failure != null) {
            throw new IOException(failure);
        }
        byte[] next;
        try {
            next = inbound.poll(20, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
        if (next == null) {
            return 0;
        }
        System.arraycopy(next, 0, buf, 0, next.length);
        tell(false, buf, next.length);
        return next.length;
    }

    @Override
    public String portName() {
        return "SCRIPTED";
    }
}
