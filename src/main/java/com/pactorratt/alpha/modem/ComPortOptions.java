package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.serial.PortSettings;

import java.util.List;

/** The options of a modem on a COM port. Its driver lists these and opens the port they describe. */
public final class ComPortOptions {

    public final ModemOption<String> port = ModemOption.comPort("comPort", "COM port")
            .askedWhenMissing().ofConnection();
    public final ModemOption<Integer> baud;
    public final ModemOption<Integer> dataBits = ModemOption.number("dataBits", "Data bits", List.of(7, 8), 8)
            .askedWhenMissing().ofConnection();
    public final ModemOption<Integer> stopBits = ModemOption.number("stopBits", "Stop bits", List.of(1, 2), 1)
            .askedWhenMissing().ofConnection();
    public final ModemOption<String> parity = ModemOption.choice("parity", "Parity",
            List.of("NONE", "EVEN", "ODD"), "NONE").askedWhenMissing().ofConnection();
    public final ModemOption<String> flowControl = ModemOption.choice("flowControl", "Flow control",
            List.of("NONE", "RTS_CTS", "XON_XOFF"), "NONE").askedWhenMissing().ofConnection();

    public ComPortOptions(int standardBaud) {
        baud = ModemOption.number("baudRate", "Baud",
                        List.of(300, 600, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200), standardBaud)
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
