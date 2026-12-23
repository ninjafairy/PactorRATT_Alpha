package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.util.DebugLog;

/** What a {@link ModemTool} gets from the program. */
public interface ToolHost {

    /** The modem, connected or left open after a failed connect. Null when there is neither. */
    ModemDriver modem();

    /** True once the modem is connected and set up. */
    boolean connected();

    /** Starts telling {@code watcher}. @return stops it again */
    Runnable watch(Watcher watcher);

    ModemPrompts prompts();

    DebugLog debugLog();

    /** Told what happens to the connection. */
    interface Watcher {

        /** Raw bytes to or from the modem, connected or not, on the thread that moved them. Don't block. */
        default void traffic(boolean transmit, byte[] bytes) {
        }

        /** On the event thread. */
        default void connected() {
        }

        /** On the event thread. It may not have been connected. */
        default void disconnected() {
        }
    }
}
