/**
 * The driver for the SCS PTC-IIpro in CRC-Hostmode. Nothing outside this package knows how that modem works.
 *
 * <p>Written from the PTC-IIpro 4.0 manual: chapter 10 for Hostmode, chapter 6 for the commands. <b>Nobody has tried it
 * on a real one yet.</b> Where a comment says what a modem really does, a PTC-II and a PTC-IIe did it, with firmware
 * 4.0 and 4.1r ({@code docs/PTC-II_Plan.md}, {@code src/test/resources/ptc2-first-contact}). What is only assumed about
 * the PTC-IIpro, and how a log would show it, is in {@code docs/Drivers/PTC-IIpro.md}.
 *
 * <p>It began as a copy of the PTC-IIe's, and shares nothing with it on purpose: a change for one modem can't
 * break the other. A fix that is for both has to be made in both.
 */
package com.pactorratt.alpha.modem.ptc2pro;
