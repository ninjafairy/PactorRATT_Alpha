package com.pactorratt.alpha.modem;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * One kind of modem: what the program has to know about it without a connection, and the way to get one.
 * There is one of each for as long as the program runs. Nothing here blocks, except {@link #prepareFiles} and
 * {@link #visitSettings}.
 */
public interface ModemType {

    /** Its value for the {@code modem} setting. Never change one: it is in users' files. */
    String id();

    /** What the user sees. */
    String name();

    /**
     * False until the driver has been tried on a real one. Then the program marks it in the list, asks before it
     * connects, and keeps a {@link ModemLog} of each connection that the user can send back.
     */
    default boolean tested() {
        return true;
    }

    /** {@link #name}, marked when nobody has tried it yet. */
    default String listedName() {
        return tested() ? name() : name() + " (untested)";
    }

    /**
     * Its folder under {@code config/modems}, for files of its own and the log. On-air reports name the modem by it too.
     * Never change one: users have it, and the server knows it.
     */
    default String folder() {
        return id();
    }

    /** The file with its quick start guide, among the manuals on the web. Null when there is none. */
    default String quickStart() {
        return null;
    }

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

    /**
     * What it does with the user's Callsign, for the tip of that field, with {@code \n} between lines. Null when it only has
     * a callsign for Pactor. Then the user can't type another one.
     */
    default String callsignUse() {
        return null;
    }

    /**
     * Why it can't take this as its callsign for anything but Pactor, in words for the user, or null when it can. Only asked
     * when there is a {@link #callsignUse}.
     *
     * @param callsign in capitals, and never empty
     */
    default String callsignProblem(String callsign) {
        return null;
    }

    /** The same for its callsign for Pactor. */
    String pactorCallsignProblem(String callsign);

    /** What it can do, as far as can be said before it is connected. See {@link ModemDriver#missing}. */
    Set<Feature> features();

    /** How it can send FEC, as far as can be said before it is connected. {@link ModemDriver#fec} knows better. */
    FecAbility fec();

    /** How long the modem keeps calling a station that doesn't answer. */
    int noAnswerSeconds();

    /**
     * How long it can go on sending after that at most, such as its callsign in Morse. The driver says when the call is
     * really over ({@link ModemListener#callFailed}), and the program only says so itself after both times.
     */
    default int signOffSeconds() {
        return 0;
    }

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

    /**
     * The settings the modem keeps itself, for the settings editor. Null when the program can't change them.
     *
     * @param options this modem's. Some of its settings may be kept there.
     */
    default ModemParameters parameters(Path configDir, OptionValues options) {
        return null;
    }

    /**
     * Reaches the modem to change its own settings. Only for one that has {@link #parameters}, and only while the
     * program isn't connected. Blocks.
     *
     * @return null when the user said no to a question
     * @throws IOException with a message for the user
     */
    default SettingsVisit visitSettings(DriverContext context, OptionValues options, ModemPrompts prompts)
            throws IOException, InterruptedException {
        throw new IOException("This modem's settings can't be restored.");
    }

    /** A driver for one connection. */
    ModemDriver driver(DriverContext context);
}
