package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.serial.PortSettings;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** The options of a modem on a COM port. Its driver lists these and opens the port they describe. */
public final class ComPortOptions {

    public final ModemOption<String> port = ModemOption.comPort("comPort", "COM port")
            .withTip("The port the modem is on. Show all ports adds those that are never a modem.")
            .askedWhenMissing().ofConnection();
    public final ModemOption<Integer> baud;
    public final ModemOption<Integer> dataBits = ModemOption.number("dataBits", "Data bits", List.of(7, 8), 8)
            .askedWhenMissing().ofConnection();
    public final ModemOption<Integer> stopBits = ModemOption.number("stopBits", "Stop bits", List.of(1, 2), 1)
            .askedWhenMissing().ofConnection();
    public final ModemOption<String> parity = ModemOption.choice("parity", "Parity",
            List.of("NONE", "EVEN", "ODD"), "NONE")
            .shownAs(Map.of("NONE", "None", "EVEN", "Even", "ODD", "Odd")).askedWhenMissing().ofConnection();
    public final ModemOption<String> flowControl;

    /** What most ports can do. */
    private static final List<Integer> SPEEDS =
            List.of(300, 600, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200);
    public static final String NO_FLOW_CONTROL = "NONE";
    public static final String RTS_CTS = "RTS_CTS";

    /** Without flow control. */
    public ComPortOptions(int standardBaud) {
        this(standardBaud, NO_FLOW_CONTROL);
    }

    /**
     * @param standardBaud        may also be one that only this modem has
     * @param standardFlowControl {@link #NO_FLOW_CONTROL} or {@link #RTS_CTS}
     */
    public ComPortOptions(int standardBaud, String standardFlowControl) {
        List<Integer> speeds = Stream.concat(SPEEDS.stream(), Stream.of(standardBaud)).distinct().sorted().toList();
        baud = ModemOption.number("baudRate", "Baud", speeds, standardBaud)
                .withTip("The speed between the PC and the modem, not the one on the air.").askedWhenMissing().ofConnection();
        flowControl = ModemOption.choice("flowControl", "Flow control",
                List.of(NO_FLOW_CONTROL, RTS_CTS, "XON_XOFF"), standardFlowControl)
                .shownAs(Map.of(NO_FLOW_CONTROL, "None", RTS_CTS, "RTS/CTS", "XON_XOFF", "XON/XOFF"))
                .askedWhenMissing().ofConnection();
    }

    public List<ModemOption<?>> all() {
        return List.of(port, baud, dataBits, stopBits, parity, flowControl);
    }

    public PortSettings settings(OptionValues options) {
        return new PortSettings(options.get(port).trim(), options.get(baud), options.get(dataBits),
                options.get(stopBits), options.get(parity), options.get(flowControl));
    }

    /** For {@link ModemType#notReady}. */
    public String notReady(OptionValues options) {
        return options.get(port).isBlank()
                ? "Select a COM port under Settings → Modem before connecting."
                : null;
    }
}
