package com.pactorratt.alpha.modem;

import com.pactorratt.alpha.modem.pk232.Pk232ModemDriver;
import com.pactorratt.alpha.serial.ByteLink;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The modems this build can use. To add one, write its driver in a package of its own and add a line
 * to {@link #BUILT_IN}. Nothing else in the program names a modem.
 */
public final class ModemDrivers {

    /**
     * @param id     its value for the {@code modem} setting. Never change one: it is in users' files.
     * @param name   what the user sees
     * @param driver makes a driver for one connection
     */
    public record Modem(String id, String name, Function<DriverContext, ModemDriver> driver) {
    }

    private static final List<Modem> BUILT_IN = List.of(
            new Modem("pk232", "PK-232", Pk232ModemDriver::new));

    /** Taken when {@code settings.json} has no {@code modem}, as every file before 0.0.121 doesn't. */
    public static final String DEFAULT_ID = "pk232";

    private final List<Modem> modems;
    private final Supplier<ByteLink> comPorts;

    /** @param comPorts makes an unopened COM port */
    public static ModemDrivers builtIn(Supplier<ByteLink> comPorts) {
        return new ModemDrivers(BUILT_IN, comPorts);
    }

    public ModemDrivers(List<Modem> modems, Supplier<ByteLink> comPorts) {
        this.modems = List.copyOf(modems);
        this.comPorts = comPorts;
    }

    /** Every built-in modem's name by its ID, in the order to list them. */
    public static Map<String, String> names() {
        Map<String, String> names = new LinkedHashMap<>();
        for (Modem modem : BUILT_IN) {
            names.put(modem.id(), modem.name());
        }
        return names;
    }

    public Supplier<ByteLink> comPorts() {
        return comPorts;
    }

    /** A driver for one connection to the modem with this ID. */
    public ModemDriver create(String id, DriverContext context) {
        for (Modem modem : modems) {
            if (modem.id().equals(id)) {
                return modem.driver().apply(context);
            }
        }
        throw new IllegalArgumentException("No driver for modem \"" + id + "\"");
    }
}
