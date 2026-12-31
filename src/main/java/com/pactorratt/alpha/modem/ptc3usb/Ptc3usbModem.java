package com.pactorratt.alpha.modem.ptc3usb;

import com.pactorratt.alpha.modem.ComPortOptions;
import com.pactorratt.alpha.modem.CommandBox;
import com.pactorratt.alpha.modem.DriverContext;
import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.Fec.Cycle;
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
import com.pactorratt.alpha.modem.SettingsVisit;
import com.pactorratt.alpha.modem.StartupWarning;
import com.pactorratt.alpha.modem.TrafficReader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The SCS PTC-IIIusb in CRC-Hostmode, over the COM port that its USB driver or the computer's Bluetooth makes. */
public final class Ptc3usbModem implements ModemType {

    public static final String ID = "ptc3usb";

    /**
     * The modem's USB driver always uses 115200 baud, and the manual says that what a program sets doesn't matter
     * (6.85). So any speed in the list should work, and this one is what it really is.
     */
    public static final ComPortOptions PORT = new ComPortOptions(115200);

    static final List<String> LEVELS = List.of(Fec.levelName(1), Fec.levelName(2), Fec.levelName(3));
    public static final ModemOption<String> HIGHEST_LEVEL =
            ModemOption.choice("highestLevel", "Highest Pactor level", LEVELS, LEVELS.getLast())
                    .withTip("A link starts at Pactor-I and goes as high as both stations can. For Pactor-III, TONES "
                            + "must also be 3, 4 or 5, and the same at both stations. PactorRATT sets 4, as SCS "
                            + "recommends, unless you choose another.");

    private static final int LEAST_MILLIVOLTS = 30;
    private static final int MOST_MILLIVOLTS = 3_000;
    private static final String LEVEL_TIP = "30 to 3000 millivolts, sent to the PTC-IIIusb at each connect. Until you "
            + "set your own, this shows what the modem has. Empty it to go back to that.";
    public static final ModemOption<Integer> PSK_LEVEL =
            ModemOption.leftToModem("pskLevel", "PSK audio level (mV)")
                    .withTip("For Pactor-II and Pactor-III. " + LEVEL_TIP);
    public static final ModemOption<Integer> FSK_LEVEL =
            ModemOption.leftToModem("fskLevel", "FSK audio level (mV)")
                    .withTip("For Pactor-I. " + LEVEL_TIP);

    /** The start of Pactor-II's modes in {@code Unproto}, and of Pactor-III's, for each cycle. */
    private static final int LEVEL_2_SHORT = 3;
    private static final int LEVEL_2_LONG = 7;
    private static final int LEVEL_3_SHORT = 30;
    private static final int LEVEL_3_LONG = 36;

    static final FecAbility FEC = fec(true);
    /** Only for a modem that says it has no Pactor-III, which none should. See {@link ModemSettings#hasPactor3}. */
    static final FecAbility FEC_WITHOUT_PACTOR_3 = fec(false);

    /** How long one try of a call takes: a Pactor cycle. */
    private static final double CYCLE_SECONDS = 1.25;
    /** MAXErr's default. */
    private static final int USUAL_TRIES = 70;

    /** What the last PTC-IIIusb had for the options the user hasn't set. */
    private final Map<ModemOption<?>, Integer> modemsOwn = new ConcurrentHashMap<>();
    private volatile int callTries = USUAL_TRIES;
    /** Whether the settings that wait for a try on a real modem can be changed already. */
    private final boolean forATry;

    private static FecAbility fec(boolean pactor3) {
        Fec normal = Fec.pactor1(100, 2);
        List<Fec> custom = new ArrayList<>();
        for (int times = 1; times <= 5; times++) {
            for (int baud : new int[] {100, 200}) {
                custom.add(Fec.pactor1(baud, times));
            }
            for (Cycle cycle : Cycle.values()) {
                for (int baud : new int[] {100, 200, 400, 800}) {
                    custom.add(new Fec(2, baud, cycle, times));
                }
                for (int speed = 1; pactor3 && speed <= 6; speed++) {
                    custom.add(new Fec(3, speed, cycle, times));
                }
            }
        }
        return new FecAbility(List.of(new FecMode("Normal", "Unproto 1*2", true, normal)), custom);
    }

    /** The mode number for the {@code Unproto} command (manual, 6.100). */
    static int unproto(Fec how) {
        boolean isLong = how.cycle() == Cycle.LONG;
        int speed = how.level() == 3 ? how.speed() - 1 : Integer.numberOfTrailingZeros(how.speed() / 100);
        return speed + switch (how.level()) {
            case 1 -> 1;
            case 2 -> isLong ? LEVEL_2_LONG : LEVEL_2_SHORT;
            default -> isLong ? LEVEL_3_LONG : LEVEL_3_SHORT;
        };
    }

    /** Remembers what the settings window shows for options that aren't set. */
    void connectedTo(Map<String, String> own) {
        modemsOwn.clear();
        if (own.containsKey(Setting.PSK_LEVEL.command)) {
            modemsOwn.put(PSK_LEVEL, Integer.valueOf(own.get(Setting.PSK_LEVEL.command)));
        }
        if (own.containsKey(Setting.FSK_LEVEL.command)) {
            modemsOwn.put(FSK_LEVEL, Integer.valueOf(own.get(Setting.FSK_LEVEL.command)));
        }
    }

    /** @param tries how often the modem calls a station that doesn't answer, or null when that isn't known */
    void calls(String tries) {
        callTries = tries == null ? USUAL_TRIES : Integer.parseInt(tries);
    }

    public Ptc3usbModem() {
        this(false);
    }

    /** @param forATry true only in a test: see {@link Parameters} */
    public Ptc3usbModem(boolean forATry) {
        this.forATry = forATry;
    }

    InitFile initFile(Path configDir) {
        return new InitFile(configDir, forATry);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "SCS PTC-IIIusb";
    }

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
        return "scs-quickstart.pdf";
    }

    @Override
    public List<ModemOption<?>> options() {
        List<ModemOption<?>> options = new ArrayList<>(PORT.all());
        options.addAll(List.of(HIGHEST_LEVEL, PSK_LEVEL, FSK_LEVEL));
        return options;
    }

    @Override
    public Integer modemsOwn(ModemOption<?> option) {
        return modemsOwn.get(option);
    }

    @Override
    public String notReady(OptionValues options) {
        for (ModemOption<Integer> level : List.of(PSK_LEVEL, FSK_LEVEL)) {
            Integer set = options.get(level);
            if (set != null && (set < LEAST_MILLIVOLTS || set > MOST_MILLIVOLTS)) {
                return level.label() + " must be " + LEAST_MILLIVOLTS + " to " + MOST_MILLIVOLTS
                        + ". Change it under Settings → Modem.";
            }
        }
        return PORT.notReady(options);
    }

    @Override
    public String pactorCallsignProblem(String callsign) {
        return Ptc3usbModemDriver.CALLSIGN.matcher(callsign).matches() ? null
                : "The PTC-IIIusb takes callsigns of 2 to 8 characters: letters, digits, / and -.";
    }

    /**
     * Not {@link Feature#CONNECT_FRAMES}: the modem hears others calling, but the manual only says so for its prompt
     * (6.49). A PTC-II and a PTC-IIe never mention it in Hostmode. That was tried with firmware 4.1r and every setting
     * that could matter ({@code docs/PTC-II_Plan.md}).
     */
    @Override
    public Set<Feature> features() {
        return EnumSet.of(Feature.LISTEN, Feature.LONG_PATH, Feature.SEIZE);
    }

    @Override
    public FecAbility fec() {
        return FEC;
    }

    @Override
    public int noAnswerSeconds() {
        return (int) Math.ceil(callTries * CYCLE_SECONDS);
    }

    /** Its Morse ID. */
    @Override
    public int signOffSeconds() {
        return (int) (LinkTracker.MORSE_ID_MS / 1_000);
    }

    @Override
    public String how(ModemAction action) {
        return switch (action) {
            case CANCEL_CALL, ABORT -> "DD";
            case LONG_PATH_CALL -> "! before the callsign";
            case SEND_THEN_CHANGEOVER -> "%Q after the text";
            case CHANGEOVER_NOW -> "%C, then %Q";
            case SEND_THEN_DISCONNECT -> "D after the text";
            case DISCONNECT_NOW -> "%C, then D; while IRS, %I first";
            case SEIZE -> "%I";
            case SEND_FEC -> "Unproto, the text, D";
            case TRANSMIT_INHIBIT -> "";
        };
    }

    @Override
    public StartupWarning startupWarning() {
        return new StartupWarning("Change some settings on your PTC-IIIusb while it is connected",
                "The program should put them back and leave Hostmode when closed normally. After a crash, it does "
                        + "that at the next connect.");
    }

    @Override
    public String macroHelp() {
        return "For the PTC-IIIusb: \\#CWID 1 sends a command from its main menu, and \\%O one of Hostmode's own.\n"
                + "Commands that would leave Hostmode or Pactor, or restart the modem, are refused.";
    }

    @Override
    public List<ModemTool> tools() {
        return List.of();
    }

    @Override
    public TrafficReader trafficReader() {
        return new HostTraffic();
    }

    @Override
    public List<CommandBox> commandBoxes() {
        return List.of(new CommandBox("Command", 24));
    }

    @Override
    public void prepareFiles(Path configDir) throws IOException {
        initFile(configDir).ensure();
    }

    @Override
    public ModemParameters parameters(Path configDir, OptionValues options) {
        return new Parameters(configDir, options, forATry);
    }

    @Override
    public SettingsVisit visitSettings(DriverContext context, OptionValues options, ModemPrompts prompts)
            throws IOException, InterruptedException {
        return new Ptc3usbModemDriver(context, this).visit(options, prompts);
    }

    @Override
    public ModemDriver driver(DriverContext context) {
        return new Ptc3usbModemDriver(context, this);
    }
}
