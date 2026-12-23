package com.pactorratt.alpha.modem;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * One kind of modem: what the program has to know about it without a connection, and the way to get one.
 * There is one of each for as long as the program runs. Nothing here blocks, except {@link #prepareFiles}.
 */
public interface ModemType {

    /** Its value for the {@code modem} setting. Never change one: it is in users' files. */
    String id();

    /** What the user sees. */
    String name();

    /** What can be set for it, in the order to show. */
    List<ModemOption<?>> options();

    /**
     * What the modem itself has for an option that has no standard value, to show until the user sets one. Null
     * when that isn't known, such as before the first connect.
     */
    default Object modemsOwn(ModemOption<?> option) {
        return null;
    }

    /** Why these can't be used to connect yet, in words for the user, or null when they can. */
    String notReady(OptionValues options);

    Set<Feature> features();

    /** How it can send FEC, as far as can be said before it is connected. {@link ModemDriver#fec} knows better. */
    FecAbility fec();

    /** How long the modem keeps calling a station that doesn't answer. */
    int noAnswerSeconds();

    /**
     * How the modem does it, such as the commands it is sent. The program puts this after its own
     * explanation in a button's tip. Empty when there is nothing to add.
     */
    String how(ModemAction action);

    StartupWarning startupWarning();

    /** How to write a macro line that is a command for this modem. Empty when it takes none. */
    String macroHelp();

    /** Windows of its own for the Dev Tools menu, in the order to list them. */
    List<ModemTool> tools();

    /** For one Debug Monitor window. */
    TrafficReader trafficReader();

    /** What to fill in to send a command by hand from the Debug Monitor. Empty when that can't be done. */
    List<CommandBox> commandBoxes();

    /** Makes any file of its own that the user may want to edit, if it isn't there yet. */
    default void prepareFiles(Path configDir) throws IOException {
    }

    /** A driver for one connection. */
    ModemDriver driver(DriverContext context);
}
