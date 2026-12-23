package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.hostmode.HostFrameCodec;
import com.pactorratt.alpha.hostmode.OpmodeParser;
import com.pactorratt.alpha.modem.TrafficReader;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * One message per whole Host block, so that how the bytes were split on the way doesn't show. Received
 * bytes outside a block, such as text from before Host Mode, are a message of their own. {@code OP} polls
 * and their replies are left out: they come all the time, and the Status Monitor shows them.
 */
final class HostTrafficReader implements TrafficReader {

    private final HostFrameCodec.FrameParser received = new HostFrameCodec.FrameParser();
    private final ByteArrayOutputStream loose = new ByteArrayOutputStream();

    @Override
    public synchronized List<byte[]> read(boolean transmit, byte[] bytes) {
        if (transmit) {
            return OpmodeParser.isCompleteOpmodeBlock(bytes) ? List.of() : List.of(bytes);
        }
        List<byte[]> messages = new ArrayList<>();
        for (byte b : bytes) {
            if (received.awaitingSoh() && b != HostFrameCodec.SOH) {
                loose.write(b);
                continue;
            }
            takeLoose(messages);
            HostFrameCodec.Frame frame = received.feed(b);
            if (frame != null && !OpmodeParser.isOpmodeFrame(frame)) {
                messages.add(frame.raw);
            }
        }
        return messages;
    }

    @Override
    public synchronized List<byte[]> quiet() {
        List<byte[]> messages = new ArrayList<>();
        takeLoose(messages);
        // Half a block that never got its end, so that it doesn't swallow the next one.
        if (!received.awaitingSoh()) {
            received.reset();
        }
        return messages;
    }

    private void takeLoose(List<byte[]> messages) {
        if (loose.size() > 0) {
            messages.add(loose.toByteArray());
            loose.reset();
        }
    }
}
