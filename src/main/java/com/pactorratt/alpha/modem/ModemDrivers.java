package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.modem.dragon.DragonModem;
import com.pactorratt.alpha.modem.dxp38.Dxp38Modem;
import com.pactorratt.alpha.modem.pk232.Pk232Modem;
import com.pactorratt.alpha.modem.pk900.Pk900Modem;
import com.pactorratt.alpha.modem.ptc2.Ptc2Modem;
import com.pactorratt.alpha.modem.ptc2e.Ptc2eModem;
import com.pactorratt.alpha.modem.ptc2ex.Ptc2exModem;
import com.pactorratt.alpha.modem.ptc2pro.Ptc2proModem;
import com.pactorratt.alpha.modem.ptc2usb.Ptc2usbModem;
import com.pactorratt.alpha.modem.ptc3usb.Ptc3usbModem;
import com.pactorratt.alpha.serial.ByteLink;

import java.util.List;
import java.util.function.Supplier;

/**
 * The modems this build can use. To add one, write its driver in a package of its own and add its
 * {@link ModemType} to {@link #builtIn}. Nothing else in the program names a modem.
 */
public final class ModemDrivers {

    /** Taken when {@code settings.json} has no {@code modem}, as every file before 0.0.121 doesn't. */
    public static final String DEFAULT_ID = "pk232";

    private final List<ModemType> types;
    private final Supplier<ByteLink> comPorts;

    /**
     * By maker: AEA's PK modems, then SCS's, then HAL's.
     *
     * @param comPorts makes an unopened COM port
     */
    public static ModemDrivers builtIn(Supplier<ByteLink> comPorts) {
        return new ModemDrivers(List.of(new Pk232Modem(), new Pk900Modem(),
                new Ptc2Modem(), new Ptc2eModem(), new Ptc2exModem(), new Ptc2proModem(), new Ptc2usbModem(),
                new Ptc3usbModem(), new DragonModem(),
                new Dxp38Modem()), comPorts);
    }

    public ModemDrivers(List<ModemType> types, Supplier<ByteLink> comPorts) {
        this.types = List.copyOf(types);
        this.comPorts = comPorts;
    }

    /** In the order to list them. */
    public List<ModemType> types() {
        return types;
    }

    public boolean has(String id) {
        return types.stream().anyMatch(type -> type.id().equals(id));
    }

    /** The modem with this ID, or the first when there is none. */
    public ModemType type(String id) {
        return types.stream().filter(type -> type.id().equals(id)).findFirst().orElse(types.getFirst());
    }

    /**
     * The modem with this ID, or all of them while nobody has set one up: a new installation has {@link #DEFAULT_ID} without
     * the user having picked it.
     *
     * @param options that modem's
     */
    public List<ModemType> usersOrAll(String id, OptionValues options) {
        ModemType type = type(id);
        return type.id().equals(DEFAULT_ID) && type.notReady(options) != null ? types : List.of(type);
    }

    /**
     * The object in {@code settings.json} that holds a modem's options, or empty for the file's own top
     * level. The PK-232's were there before there was a choice, and builds up to 0.0.120 still read them
     * there. No other modem's are, so those builds never open another modem's port.
     */
    public static String settingsSection(String id) {
        return DEFAULT_ID.equals(id) ? "" : id;
    }

    public Supplier<ByteLink> comPorts() {
        return comPorts;
    }
}
