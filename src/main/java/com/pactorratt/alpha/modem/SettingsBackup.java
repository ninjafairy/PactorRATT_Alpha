package com.pactorratt.alpha.modem;

import java.util.Map;

/**
 * What a modem's settings were at some connect.
 *
 * @param file   its name
 * @param made   when, for the user
 * @param modem  which modem, for the user
 * @param values each setting's, by the modem's own name for it
 */
public record SettingsBackup(String file, String made, String modem, Map<String, String> values) {
}
