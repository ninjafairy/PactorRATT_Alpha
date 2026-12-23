package com.pactorratt.alpha.testrig;

import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialByteListener;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Listener handling shared by the rig's links. */
abstract class TestLink implements ByteLink {

    private final List<SerialByteListener> listeners = new CopyOnWriteArrayList<>();

    @Override
    public final void addByteListener(SerialByteListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    @Override
    public final void removeByteListener(SerialByteListener listener) {
        listeners.remove(listener);
    }

    final void tell(boolean transmit, byte[] data, int length) {
        if (length <= 0) {
            return;
        }
        for (SerialByteListener listener : listeners) {
            listener.onSerialBytes(transmit, data, 0, length);
        }
    }
}
