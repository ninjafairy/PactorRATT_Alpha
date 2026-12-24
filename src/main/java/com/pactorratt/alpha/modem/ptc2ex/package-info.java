/**
 * The driver for the SCS PTC-IIex in CRC-Hostmode. Nothing outside this package knows how that modem works.
 *
 * <p>It began as a copy of the PTC-IIe's, and shares nothing with it on purpose: a change for one modem can't
 * break the other. A fix that is for both has to be made in both.
 *
 * <p><b>Nobody has tried it on a real PTC-IIex yet.</b> It follows the PTC-IIex 4.0 manual: chapter 10 for Hostmode and
 * chapter 6 for the commands. Where a comment here says what a real modem did, that was a PTC-II or a PTC-IIe
 * ({@code docs/PTC-II_Plan.md}, {@code src/test/resources/ptc2-first-contact}). What is assumed, and what a log would
 * show if that is wrong, is in {@code docs/Drivers/PTC-IIex.md}.
 */
package com.pactorratt.alpha.modem.ptc2ex;
