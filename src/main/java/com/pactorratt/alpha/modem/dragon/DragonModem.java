package com.pactorratt.alpha.modem.dragon;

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

/**
 * The SCS P4dragon modems DR-7000, DR-7400 and DR-7800 in CRC-Hostmode, over the COM port that SCS's USB driver makes.
 * Bluetooth can give the PC a COM port too, which wasn't tried. Ethernet, which some have, isn't supported.
 */
public final class DragonModem implements ModemType {

    public static final String ID = "dragon";

    /**
     * The one speed its USB port works at. No other modem has it. The manual doesn't mention it, but the programs that
     * support a P4dragon all use it.
     */
    static final int USB_BAUD = 829_440;
    public static final ComPortOptions PORT = new ComPortOptions(USB_BAUD);

    static final List<String> LEVELS = List.of(Fec.levelName(1), Fec.levelName(2), Fec.levelName(3), Fec.levelName(4));
    public static final ModemOption<String> HIGHEST_LEVEL =
            ModemOption.choice("highestLevel", "Highest Pactor level", LEVELS, LEVELS.getLast())
                    .withTip("A link starts at Pactor-I and goes as high as both stations can. For Pactor-III and "
                            + "Pactor-4, TONES must be 3 or more. PactorRATT sets 4, unless you choose another.");

    private static final int LEAST_MILLIVOLTS = 10;
    private static final int MOST_MILLIVOLTS = 9_000;
    private static final String LEVEL_TIP = "10 to 9000 millivolts, set on the P4dragon at each connect. Until you set "
            + "your own, this shows what the modem has. Empty it to go back to that.";
    public static final ModemOption<Integer> PSK_LEVEL =
            ModemOption.leftToModem("pskLevel", "PSK audio level (mV)")
                    .withTip("For Pactor-II, Pactor-III and Pactor-4. " + LEVEL_TIP);
    public static final ModemOption<Integer> FSK_LEVEL =
            ModemOption.leftToModem("fskLevel", "FSK audio level (mV)")
                    .withTip("For Pactor-I. " + LEVEL_TIP);

    /** The speeds of each level that has them in both cycles. From Pactor-III on, speed levels. */
    private static final Map<Integer, List<Integer>> SPEEDS = Map.of(2, List.of(100, 200, 400, 800),
            3, List.of(1, 2, 3, 4, 5, 6), 4, List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
    /** Below it, Pactor-4's short cycle has no room for text (manual, Unproto). */
    private static final int FIRST_WITH_TEXT = 5;

    /** All of it, also in a modem without a license: see {@link DragonModemDriver}. */
    static final FecAbility FEC = allFec();

    /** How long one try of a call takes: a Pactor cycle. */
    private static final double CYCLE_SECONDS = 1.25;
    /** MAXError's default. */
    private static final int USUAL_TRIES = 70;

    /** What the last P4dragon had for the options the user hasn't set. */
    private final Map<ModemOption<?>, Integer> modemsOwn = new ConcurrentHashMap<>();
    private volatile int callTries = USUAL_TRIES;
    /** Whether the settings that wait for a try on a real modem can be changed already. */
    private final boolean forATry;

    private static FecAbility allFec() {
        List<Fec> custom = new ArrayList<>();
        for (int times = 1; times <= 5; times++) {
            custom.add(Fec.pactor1(100, times));
            custom.add(Fec.pactor1(200, times));
            for (int level = 2; level <= 4; level++) {
                for (int speed : SPEEDS.get(level)) {
                    if (level < 4 || speed >= FIRST_WITH_TEXT) {
                        custom.add(new Fec(level, speed, Cycle.SHORT, times));
                    }
                    custom.add(new Fec(level, speed, Cycle.LONG, times));
                }
            }
        }
        return new FecAbility(List.of(new FecMode("Normal", "Unproto 1*2", true, Fec.pactor1(100, 2))), custom);
    }

    /** The mode number for the {@code Unproto} command. The manual lists them all. */
    static int unproto(Fec how) {
        boolean isLong = how.cycle() == Cycle.LONG;
        // 0 for 100 baud, 1 for 200 and so on.
        int doubled = Integer.numberOfTrailingZeros(how.speed() / 100);
        return switch (how.level()) {
            case 1 -> 1 + doubled;
            case 2 -> (isLong ? 7 : 3) + doubled;
            case 3 -> (isLong ? 35 : 29) + how.speed();
            default -> (isLong ? 410 : 400) + how.speed();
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

    public DragonModem() {
        this(false);
    }

    /** @param forATry true only in a test: see {@link Parameters} */
    public DragonModem(boolean forATry) {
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
        return "SCS P4dragon";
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
        return DragonModemDriver.CALLSIGN.matcher(callsign).matches() ? null
                : "The P4dragon takes callsigns of 2 to 8 characters: letters, digits, / and -.";
    }

    /**
     * Not {@link Feature#CONNECT_FRAMES}: the modem hears others calling, but the manual only has it say so at the
     * prompt (Listen). A PTC-II and a PTC-IIe never do in Hostmode ({@code docs/PTC-II_Plan.md}). One that did would
     * show it as received text.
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
        return new StartupWarning("Change some settings on your P4dragon while it is connected",
                "The program should put them back and leave Hostmode when closed normally. After a crash, it does "
                        + "that at the next connect.");
    }

    @Override
    public String macroHelp() {
        return "For the P4dragon: \\#CWID 1 sends a command from its main menu, and \\%O one of Hostmode's own.\n"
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
        return new DragonModemDriver(context, this).visit(options, prompts);
    }

    @Override
    public ModemDriver driver(DriverContext context) {
        return new DragonModemDriver(context, this);
    }
}
