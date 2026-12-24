/**
 * The driver for the SCS PTC-IIusb in CRC-Hostmode. Nothing outside this package knows how that modem works.
 *
 * <p>It began as a copy of the PTC-IIe's, and shares nothing with it on purpose: a change for one modem can't
 * break the other. A fix that is for both has to be made in both.
 *
 * <p>Sources: the PTC-IIusb 4.0 manual, chapter 10 for Hostmode and chapter 6 for the commands. What it doesn't say is
 * from what a real PTC-II and PTC-IIe did ({@code docs/PTC-II_Plan.md}, {@code src/test/resources/ptc2-first-contact}).
 * Nobody has tried this driver on a real PTC-IIusb yet. What to look at then is in {@code docs/Drivers/PTC-IIusb.md}.
 */
package com.pactorratt.alpha.modem.ptc2usb;
