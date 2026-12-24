/**
 * The driver for the HAL DXP38 in P-MODE, which is HAL's name for Pactor-I. Nothing outside this package knows how
 * that modem works.
 *
 * <ul>
 * <li>{@code Dxp38ModemDriver} runs one connection. {@code LinkTracker} turns what the modem reports into events.
 * <li>{@code Command} and {@code ReportReader} are the two directions of the wire format.
 * <li>{@code SerialLine} sends commands and finds their answers. {@code TextFeeder} sends the text.
 * </ul>
 *
 * <p>The source is HAL's Engineering Document E2005 Rev. D (2006), the serial interface of the DSP4100 and the DXP38.
 * Numbers in comments, such as 2.4, are its sections. "The manual" is the DXP38 operator's manual of 1999. Nobody has
 * tried any of this on a real modem yet: {@code docs/Drivers/DXP38.md} lists what was only assumed.
 */
package com.pactorratt.alpha.modem.dxp38;
