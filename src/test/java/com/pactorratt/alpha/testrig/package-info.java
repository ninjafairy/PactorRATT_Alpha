/**
 * Two-station test rig: runs two copies of the program from two folders, presses their real buttons
 * from a script, and records every byte to and from each TNC. See {@code docs/Test_Rig.md}.
 *
 * <p>This is test code, so it is never in a normal jar. {@code testStations.ps1} adds it to a copy of
 * the jar, which only runs in a folder marked as a cable test station.
 */
package com.pactorratt.alpha.testrig;
