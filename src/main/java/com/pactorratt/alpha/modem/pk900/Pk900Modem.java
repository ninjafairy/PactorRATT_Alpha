package com.pactorratt.alpha.modem.pk900;

import com.pactorratt.alpha.modem.ComPortOptions;
import com.pactorratt.alpha.modem.CommandBox;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.StartupWarning;
import com.pactorratt.alpha.modem.TrafficReader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The AEA PK-900 in Host Mode, over a COM port. It began as a copy of the PK-232's driver, which PK-900s used before.
 * Pactor only works on its radio port 1.
 */
public final class Pk900Modem implements ModemType {

    public static final String ID = "pk900";

    /** 9600 8N1. */
    public static final ComPortOptions PORT = new ComPortOptions(9600);
    public static final ModemOption<Integer> WRAP_COLUMNS =
            ModemOption.number("wrapColumns", "Wrap lines after", List.of(), 80)
                    .withUnit("characters")
                    .withTip("Sent to the modem as AA at each connect.")
                    .askedWhenMissing();
    // Not asked: the default sends nothing, which is what builds without this setting did.
    public static final ModemOption<Boolean> XMIT_ENABLE_ON_LAUNCH =
            ModemOption.onOff("xmitEnableOnLaunch", "At each connect", "Switch XMIT Inhibit off", false)
                    .withTip("Sends XO Y (XMITOK ON), which clears an XMIT Inhibit left on in the modem. "
                            + "Unticked, it stays as it is.");
    /** The spaced key is already in users' files. */
    public static final ModemOption<Boolean> DISPLAY_STARTUP =
            ModemOption.onOff("Display Startup", "At each connect", "Show the modem's startup text", false)
                    .formerly("displayStartup")
                    .withTip("Shows the PK-900's startup text, and what firmware and hardware it has ($0009).");

    private volatile int callSeconds = 60;

    /** One for as long as the program runs, because a check outlives its window. */
    private final PdBugCheck pdBugCheck = new PdBugCheck();

    private final List<ModemTool> tools = List.of(
            new ModemTool("Status Monitor…", true, StatusMonitorWindow::new),
            new ModemTool("UBIT 10…", true, Ubit10MonitorWindow::new),
            new ModemTool("PD bug check…", false, pdBugCheck::open));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "PK-900";
    }

    /** This driver itself wasn't. As a PK-232, a PK-900 worked. */
    @Override
    public boolean tested() {
        return false;
    }

    @Override
    public String folder() {
        return ModemFolder.NAME;
    }

    @Override
    public String quickStart() {
        return "packratt-quickstart.pdf";
    }

    @Override
    public List<ModemOption<?>> options() {
        List<ModemOption<?>> options = new ArrayList<>(PORT.all());
        options.addAll(List.of(WRAP_COLUMNS, XMIT_ENABLE_ON_LAUNCH, DISPLAY_STARTUP));
        return options;
    }

    @Override
    public String notReady(OptionValues options) {
        return PORT.notReady(options);
    }

    @Override
    public String callsignUse() {
        return "MYCALL in the PK-900, for packet: one callsign, or one for each radio port, such as N7ML/N7ML-1.\n"
                + "One alone is for radio port 1. The PK-900 keeps it after you disconnect. Empty leaves it alone.";
    }

    @Override
    public String callsignProblem(String callsign) {
        return Calls.packetProblem(callsign);
    }

    @Override
    public String pactorCallsignProblem(String callsign) {
        return Calls.pactorProblem(callsign);
    }

    @Override
    public Set<Feature> features() {
        return EnumSet.allOf(Feature.class);
    }

    /** As nearly every PK-232 does, until the check at the first connect knows better. */
    @Override
    public FecAbility fec() {
        return Pk900ModemDriver.FEC_WITH_PD_BUG;
    }

    /** ARQTMO, as it was on the last TNC, or its factory value. */
    @Override
    public int noAnswerSeconds() {
        return callSeconds;
    }

    /** @param seconds what ARQTMO is now, or null when the TNC doesn't say */
    void calls(String seconds) {
        if (seconds != null) {
            callSeconds = Math.max(1, Integer.parseInt(seconds));
        }
    }

    @Override
    public String how(ModemAction action) {
        return switch (action) {
            case CANCEL_CALL, ABORT -> "TC, then RC";
            case LONG_PATH_CALL -> "! before the callsign";
            case SEND_THEN_CHANGEOVER -> "CTRL-Z after the text";
            case CHANGEOVER_NOW -> "TC, then CTRL-Z";
            case SEND_THEN_DISCONNECT -> "CTRL-D after the text";
            case DISCONNECT_NOW -> "TC, then CTRL-D; while IRS, AG first";
            case SEIZE -> "AG";
            case SEND_FEC -> "PD, the text, CTRL-D";
            case TRANSMIT_INHIBIT -> "XMITOK OFF";
        };
    }

    @Override
    public StartupWarning startupWarning() {
        return new StartupWarning("Change some settings on your PK-900 while it is connected",
                "The program should put them back and exit host mode when closed normally. Your callsigns stay. "
                        + "After a crash, it does that at the next connect.");
    }

    @Override
    public String macroHelp() {
        return "For the PK-900: \\XX payload sends a Host command. The first space after the mnemonic is\n"
                + "removed, same as in init.ini. OP, MM, and AE are refused.";
    }

    @Override
    public List<ModemTool> tools() {
        return tools;
    }

    @Override
    public TrafficReader trafficReader() {
        return new HostTrafficReader();
    }

    @Override
    public List<CommandBox> commandBoxes() {
        return List.of(new CommandBox("Command", 4), new CommandBox("Payload", 20));
    }

    @Override
    public void prepareFiles(Path configDir) throws IOException {
        new InitFile(configDir).ensure();
    }

    @Override
    public ModemParameters parameters(Path configDir, OptionValues options) {
        return new Parameters(configDir);
    }

    @Override
    public SettingsVisit visitSettings(DriverContext context, OptionValues options, ModemPrompts prompts)
            throws IOException, InterruptedException {
        return new Pk900ModemDriver(context, this).visit(options, prompts);
    }

    @Override
    public ModemDriver driver(DriverContext context) {
        return new Pk900ModemDriver(context, this);
    }
}
