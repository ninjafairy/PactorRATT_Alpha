package com.pactorratt.alpha.modem.pk232;

import com.pactorratt.alpha.hostmode.HostCommandIni;
import com.pactorratt.alpha.modem.ComPortOptions;
import com.pactorratt.alpha.modem.CommandBox;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.StartupWarning;
import com.pactorratt.alpha.modem.TrafficReader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The AEA PK-232 family in Host Mode, over a COM port. */
public final class Pk232Modem implements ModemType {

    public static final String ID = "pk232";

    /** 9600 8N1. */
    public static final ComPortOptions PORT = new ComPortOptions(9600);
    public static final ModemOption<Integer> WRAP_COLUMNS =
            ModemOption.number("wrapColumns", "Wrap columns", List.of(), 80)
                    .withTip("Sent to the TNC as AA at each connect.")
                    .askedWhenMissing();
    // Not asked: the default sends nothing, which is what builds without this setting did.
    public static final ModemOption<Boolean> XMIT_ENABLE_ON_LAUNCH =
            ModemOption.onOff("xmitEnableOnLaunch", "XMIT enable on launch", false)
                    .withTip("On every TNC connect, send XO Y (XMITOK ON), which clears XMIT Inhibit. "
                            + "Unchecked sends nothing and leaves the TNC as it is.");
    /** The spaced key is already in users' files. */
    public static final ModemOption<Boolean> DISPLAY_STARTUP =
            ModemOption.onOff("Display Startup", "Display Startup", false)
                    .formerly("displayStartup")
                    .withTip("Show the PK-232's startup text and its firmware and hardware ($0009) on connect.");

    /** One for as long as the program runs, because a check outlives its window. */
    private final PdBugCheck pdBugCheck = new PdBugCheck();

    private final List<ModemTool> tools = List.of(
            new ModemTool("Status Monitor…", true, StatusMonitorWindow::new),
            new ModemTool("UBIT 10…", true, Ubit10MonitorWindow::new),
            new ModemTool("PD bug check…", false, pdBugCheck::open),
            new ModemTool("Display…", true, DisplayMonitorWindow::new),
            new ModemTool("Preview in-testing notify", false, host -> {
                Pk232ModemDriver.inTestingNotice(host.prompts(), "in testing PK-900");
                return null;
            }));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "PK-232";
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
    public Set<Feature> features() {
        return EnumSet.allOf(Feature.class);
    }

    @Override
    public List<FecMode> fecModes() {
        return Pk232ModemDriver.fecModes();
    }

    /** ARQTMO's default. */
    @Override
    public int noAnswerSeconds() {
        return 60;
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
        return new StartupWarning("Wipe all your settings on your PK-232",
                "The program should properly exit host mode when closed normally.");
    }

    @Override
    public String macroHelp() {
        return "For the PK-232: \\XX payload sends a Host command. The first space after the mnemonic is\n"
                + "removed, same as in config.ini. OP, MM, and AE are refused.";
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
        new HostCommandIni(configDir).ensureFile();
    }

    @Override
    public ModemDriver driver(DriverContext context) {
        return new Pk232ModemDriver(context);
    }
}
