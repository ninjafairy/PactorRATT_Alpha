package com.pactorratt.alpha.config;

import com.pactorratt.alpha.modem.Fec;
import com.pactorratt.alpha.modem.FecAbility;
import com.pactorratt.alpha.modem.ModemOption;

import java.util.List;

/**
 * The FEC choices the program keeps for each modem that can send FEC. They are saved with the modem's own
 * options but aren't in its settings window. A choice the modem can't do now is kept for when it can.
 */
public final class FecSettings {

    /** The FEC window's own custom FEC, as {@link Fec#saved}. */
    public static final ModemOption<String> CUSTOM = ModemOption.text("fecCustom", "Custom FEC", "");
    /** What a CQ goes out as: a name out of {@link FecAbility}. Empty means the standard one. */
    public static final ModemOption<String> CQ_MODE = ModemOption.text("cqFec", "FEC for CQ", "");
    public static final ModemOption<String> CQ_CUSTOM = ModemOption.text("cqFecCustom", "Custom FEC for CQ", "");

    static final List<ModemOption<?>> ALL = List.of(CUSTOM, CQ_MODE, CQ_CUSTOM);

    private FecSettings() {
    }
}
