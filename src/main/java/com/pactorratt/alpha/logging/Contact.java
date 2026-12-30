package com.pactorratt.alpha.logging;

import com.pactorratt.alpha.radio.Frequency;

import java.time.Instant;

/**
 * One contact, ready to log. A blank text field is one the operator left empty.
 *
 * @param mode        as the operator sees it, such as {@code Pactor}
 * @param band        ADIF band name, such as {@code 20M}
 * @param powerWatts  digits with at most one period
 * @param stationCall the operator's own, without {@code /P} and the like
 */
public record Contact(String call, String name, String qth, String mode, Frequency frequency, String band,
                      Instant begin, Instant end, String sent, String received, String powerWatts,
                      String stationCall) {
}
