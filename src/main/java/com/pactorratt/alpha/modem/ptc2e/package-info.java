/**
 * The driver for the SCS PTC-IIe in CRC-Hostmode. Nothing outside this package knows how that modem works.
 *
 * <p>It began as a copy of the PTC-II's, and shares nothing with it on purpose: a change for one modem can't
 * break the other. A fix that is for both has to be made in both.
 *
 * <p>Sources: the PTC-IIe 4.0 manual, chapter 10 for Hostmode and chapter 6 for the commands, and what a real
 * one answered ({@code docs/PTC-II_Plan.md}, {@code src/test/resources/ptc2-first-contact}).
 */
package com.pactorratt.alpha.modem.ptc2e;
