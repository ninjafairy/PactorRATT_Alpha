package com.pactorratt.alpha.onair;

import java.net.URI;

/**
 * Where on-air reports go, and what kind they are.
 *
 * @param simulated true for a station that isn't really on the air. The server keeps its reports off the public list
 */
public record ReportServer(URI address, boolean simulated) {

    /** For everyone but a test station. */
    public static final ReportServer PUBLIC =
            new ReportServer(URI.create("https://updates.pactorratt.com/checkin/pactorratt"), false);
}
