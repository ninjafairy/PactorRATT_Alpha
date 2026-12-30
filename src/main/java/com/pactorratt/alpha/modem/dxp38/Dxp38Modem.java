package com.pactorratt.alpha.modem.dxp38;

import com.pactorratt.alpha.modem.ComPortOptions;
import com.pactorratt.alpha.modem.CommandBox;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.FecMode;
import com.pactorratt.alpha.modem.Feature;
import com.pactorratt.alpha.modem.ModemAction;
import com.pactorratt.alpha.modem.ModemDriver;
import com.pactorratt.alpha.modem.ModemOption;
import com.pactorratt.alpha.modem.ModemParameters;
import com.pactorratt.alpha.modem.ModemPrompts;
import com.pactorratt.alpha.modem.ModemTool;
import com.pactorratt.alpha.modem.ModemType;
import com.pactorratt.alpha.modem.OptionValues;
import com.pactorratt.alpha.modem.StartupWarning;
import com.pactorratt.alpha.modem.TrafficReader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** The HAL DXP38 in P-MODE, over a COM port. */
public final class Dxp38Modem implements ModemType {

    public static final String ID = "dxp38";

    /**
     * The modem only knows 9600 8N1 (2.2). RTS_CTS means that the driver goes by CTS, not the computer: see
     * {@link SerialLine}. Anything else means that it doesn't, for a cable without that wire.
     */
    public static final ComPortOptions PORT = new ComPortOptions(9600, ComPortOptions.RTS_CTS);

    /** "Sends each character 2 to 5 times" (manual, 3.17.3). E2005 has 0 to 255, and doesn't say what 0 and 1 do. */
    private static final int FEWEST_REPEATS = 2;
    private static final int MOST_REPEATS = 5;
    static final FecAbility FEC = new FecAbility(
            List.of(new FecMode("Normal", "FEC rate 100, repeat 2", true, Fec.pactor1(100, 2))),
            Stream.of(100, 200).flatMap(baud -> IntStream.rangeClosed(FEWEST_REPEATS, MOST_REPEATS)
                    .mapToObj(times -> Fec.pactor1(baud, times))).toList());

    private volatile int tries = Integer.parseInt(Setting.MAX_ERRORS.standard);

    /** One notice in a run of the program is enough. */
    private final AtomicBoolean toldNoListen = new AtomicBoolean();

    void tellNoListen(ModemPrompts prompts) {
        if (toldNoListen.compareAndSet(false, true)) {
            prompts.notice("No Listen", "The firmware of this DXP38 has no Listen, so it can't show other stations.\n"
                    + "Calls and FEC work without it.", 10);
        }
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "HAL DXP38";
    }

    @Override
    public boolean tested() {
        return false;
    }

    @Override
    public String folder() {
        return "DXP38";
    }

    @Override
    public List<ModemOption<?>> options() {
        return PORT.all();
    }

    @Override
    public String notReady(OptionValues options) {
        return PORT.notReady(options);
    }

    @Override
    public String pactorCallsignProblem(String callsign) {
        return Dxp38ModemDriver.CALLSIGN.matcher(callsign).matches() ? null
                : "The DXP38 takes callsigns of up to 8 characters: letters, digits, / and -.";
    }

    /**
     * Not {@link Feature#CONNECT_FRAMES}: the modem reports others being called only in CLOVER ({@code $8028}, 3.6).
     * Listen can turn out to be missing: {@link ModemDriver#missing}.
     */
    @Override
    public Set<Feature> features() {
        return EnumSet.of(Feature.LISTEN, Feature.LONG_PATH, Feature.SEIZE, Feature.XMIT_INHIBIT);
    }

    @Override
    public FecAbility fec() {
        return FEC;
    }

    /**
     * With the standard 80 tries it calls for 100 s, or 112 s over the long path, where a cycle takes 1.4 s. A little
     * more, because after this the program shows no Cancel button any more, and the modem must have stopped by then.
     */
    @Override
    public int noAnswerSeconds() {
        return (int) Math.ceil(tries * 1.4) + 8;
    }

    void tries(int tries) {
        this.tries = tries;
    }

    @Override
    public String how(ModemAction action) {
        return switch (action) {
            case CANCEL_CALL, ABORT -> "$8006";
            case LONG_PATH_CALL -> "$801A";
            case SEND_THEN_CHANGEOVER -> "$800C after the text";
            case CHANGEOVER_NOW -> "$800C, behind the few characters the modem already has";
            case SEND_THEN_DISCONNECT -> "$8007 after the text";
            case DISCONNECT_NOW -> "$8007, behind the few characters the modem already has; while IRS, $8088";
            case SEIZE -> "$8087";
            case SEND_FEC -> "$801C, the text, $8007";
            case TRANSMIT_INHIBIT -> "$80CA, which blocks PTT; the sound still goes out, so VOX would transmit";
        };
    }

    @Override
    public StartupWarning startupWarning() {
        return new StartupWarning("Change some settings on your DXP38, until it is switched off",
                "The DXP38 stays in P-MODE standby and doesn't answer calls. Switch it off and on before you use it "
                        + "with another program.");
    }

    @Override
    public String macroHelp() {
        return "";
    }

    @Override
    public List<ModemTool> tools() {
        return List.of();
    }

    @Override
    public TrafficReader trafficReader() {
        return new Traffic();
    }

    @Override
    public List<CommandBox> commandBoxes() {
        return List.of(new CommandBox("Command in hex, such as 80A0", 24));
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
    public ModemDriver driver(DriverContext context) {
        return new Dxp38ModemDriver(context, this);
    }
}
