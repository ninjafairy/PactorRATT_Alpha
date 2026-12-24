/**
 * The driver for the SCS PTC-IIIusb in CRC-Hostmode. Nothing outside this package knows how that modem works.
 *
 * <p>It began as a copy of the PTC-IIe's, and shares nothing with it on purpose: a change for one modem can't
 * break the other. A fix that is for both has to be made in both.
 *
 * <p>Source: the PTC-IIIusb manual 4.1, chapter 10 for Hostmode and chapter 6 for the commands. Nobody has tried this
 * driver on a real one yet. Where a comment says what a modem did or how long it took, that was a PTC-II or a PTC-IIe
 * with firmware 4.0 or 4.1r ({@code docs/PTC-II_Plan.md}). What is only assumed about the PTC-IIIusb is listed in
 * {@code docs/Drivers/PTC-IIIusb.md}.
 */
package com.pactorratt.alpha.modem.ptc3usb;
