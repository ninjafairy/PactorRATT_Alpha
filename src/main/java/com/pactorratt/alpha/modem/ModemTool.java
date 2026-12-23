package com.pactorratt.alpha.modem;

import javax.swing.JFrame;
import java.util.function.Function;

/**
 * An entry in the Dev Tools menu that belongs to one modem. The program shows its window, keeps to one
 * at a time, and closes it when another modem is picked. It stays open through a disconnect.
 *
 * @param name         what the menu says
 * @param showsTraffic true when its window is still useful after a failed connect. The connection is
 *                     then left open for as long as the window is.
 * @param open         makes the window, without showing it, or does its work and returns null when it
 *                     has none. Called on the event thread.
 */
public record ModemTool(String name, boolean showsTraffic, Function<ToolHost, JFrame> open) {
}
