package com.pactorratt.alpha.modem;

import java.util.List;

/**
 * Puts raw traffic together into whole messages for the Debug Monitor, however the bytes arrive. It holds
 * half-received ones, so each window needs its own.
 */
public interface TrafficReader {

    /** @return the messages these bytes complete, without any that would only be clutter */
    List<byte[]> read(boolean transmit, byte[] bytes);

    /** Called when nothing has been received for a moment. @return received bytes that are in no message */
    List<byte[]> quiet();
}
