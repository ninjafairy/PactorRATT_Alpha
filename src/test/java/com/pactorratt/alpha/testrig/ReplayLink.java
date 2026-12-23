package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.PortSettings;
import com.pactorratt.alpha.modem.pk232.HostFrameCodec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * A fake port that plays one recorded conversation. The program must write exactly what it wrote in
 * the recording, in the same order, and gets the real TNC's answer to each write.
 */
final class ReplayLink extends TestLink {

    private record Step(byte[] sent, byte[] answer) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final LinkedBlockingQueue<byte[]> inbound = new LinkedBlockingQueue<>();
    private volatile boolean open;
    private int next;

    /** @param action the recording is played from the last time the script did this */
    ReplayLink(String capture, String action) {
        int start = capture.lastIndexOf(" " + CaptureLog.DO + " " + action);
        if (start < 0) {
            throw new IllegalArgumentException("The recording has no \"" + action + "\"");
        }
        byte[] sent = null;
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        for (String line : capture.substring(start).split("\n")) {
            String[] part = line.strip().split(" ", 3);
            if (part.length < 3) {
                continue;
            }
            if (part[1].equals(CaptureLog.TX)) {
                if (sent != null) {
                    steps.add(new Step(sent, answer.toByteArray()));
                }
                sent = HexFormat.ofDelimiter(" ").parseHex(part[2]);
                answer.reset();
            } else if (part[1].equals(CaptureLog.RX) && sent != null) {
                answer.writeBytes(HexFormat.ofDelimiter(" ").parseHex(part[2]));
            }
        }
        if (sent != null) {
            steps.add(new Step(sent, answer.toByteArray()));
        }
    }

    /** What the recording has that the program hasn't sent yet. */
    synchronized List<String> notSent() {
        return steps.subList(next, steps.size()).stream().map(s -> HostFrameCodec.toHex(s.sent())).toList();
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
    public synchronized void write(byte[] data) throws IOException {
        String expected = next < steps.size() ? HostFrameCodec.toHex(steps.get(next).sent()) : "nothing more";
        if (!expected.equals(HostFrameCodec.toHex(data))) {
            throw new IOException("Write " + (next + 1) + " was " + HostFrameCodec.toHex(data)
                    + ", but the recording has " + expected);
        }
        tell(true, data, data.length);
        inbound.add(steps.get(next++).answer());
    }

    @Override
    public int read(byte[] buf) {
        if (!open) {
            return -1;
        }
        byte[] answer;
        try {
            answer = inbound.poll(20, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
        if (answer == null) {
            return 0;
        }
        if (answer.length > buf.length) {
            throw new IllegalStateException("A recorded answer is longer than the read buffer");
        }
        System.arraycopy(answer, 0, buf, 0, answer.length);
        tell(false, buf, answer.length);
        return answer.length;
    }

    @Override
    public String portName() {
        return "REPLAY";
    }
}
