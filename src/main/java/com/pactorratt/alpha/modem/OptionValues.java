package com.pactorratt.alpha.modem;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The values of one modem's options. One that was never set has its standard value, which can be null. */
public final class OptionValues {

    private final Map<String, Object> values = new ConcurrentHashMap<>();

    /** Safe, because only {@link #set} puts a value in, and it takes the option's own type. */
    @SuppressWarnings("unchecked")
    public <T> T get(ModemOption<T> option) {
        Object value = values.get(option.key());
        return value == null ? option.standard() : (T) value;
    }

    public <T> void set(ModemOption<T> option, T value) {
        if (value == null) {
            values.remove(option.key());
        } else {
            values.put(option.key(), value);
        }
    }

    /** True until one has been set. */
    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** These values as they are now, whatever is set later. */
    public OptionValues copy() {
        OptionValues copy = new OptionValues();
        copy.values.putAll(values);
        return copy;
    }
}
