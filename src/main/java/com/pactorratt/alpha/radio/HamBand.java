package com.pactorratt.alpha.radio;

import java.math.BigDecimal;

/**
 * Amateur bands by their ADIF names and ranges, within what {@link Frequency} accepts. These are the
 * widest ranges in use anywhere. They don't say what a license or country allows.
 */
public enum HamBand {
    B160M("160M", "1800", "2000"),
    B80M("80M", "3500", "4000"),
    B60M("60M", "5060", "5450"),
    B40M("40M", "7000", "7300"),
    B30M("30M", "10100", "10150"),
    B20M("20M", "14000", "14350"),
    B17M("17M", "18068", "18168"),
    B15M("15M", "21000", "21450"),
    B12M("12M", "24890", "24990"),
    B10M("10M", "28000", "29700"),
    B6M("6M", "50000", "54000"),
    B4M("4M", "70000", "71000"),
    B2M("2M", "144000", "148000"),
    B1_25M("1.25M", "222000", "225000"),
    B70CM("70CM", "420000", "450000");

    private final String label;
    private final BigDecimal lowKhz;
    private final BigDecimal highKhz;

    HamBand(String label, String lowKhz, String highKhz) {
        this.label = label;
        this.lowKhz = new BigDecimal(lowKhz);
        this.highKhz = new BigDecimal(highKhz);
    }

    /** The ADIF band name, such as {@code 20M}. */
    public String label() {
        return label;
    }

    /** The band holding {@code frequency}, edges included, or null outside every band. */
    public static HamBand of(Frequency frequency) {
        for (HamBand band : values()) {
            if (frequency.khz().compareTo(band.lowKhz) >= 0 && frequency.khz().compareTo(band.highKhz) <= 0) {
                return band;
            }
        }
        return null;
    }
}
