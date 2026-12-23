package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.serial.ByteLink;
import com.pactorratt.alpha.serial.SerialByteListener;
import com.pactorratt.alpha.util.DebugLog;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What a driver gets from the program when it is made.
 *
 * @param configDir where a driver may keep a file of its own
 * @param comPorts  makes an unopened COM port, for a modem that uses one
 * @param traffic   told of every raw byte to and from the modem, for the monitor windows
 * @param monitorNote puts a line in the Debug Monitor, to explain traffic that nothing on screen caused
 */
public record DriverContext(DebugLog debugLog, Path configDir, Supplier<ByteLink> comPorts,
                            SerialByteListener traffic, Consumer<String> monitorNote) {
}
