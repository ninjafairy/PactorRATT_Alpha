/**
 * The driver for the SCS P4dragon in CRC-Hostmode. Nothing outside this package knows how that modem works.
 *
 * <p>It began as a copy of the PTC-IIe's, and shares nothing with it on purpose: a change for one modem can't
 * break the other. A fix that is for both has to be made in both.
 *
 * <p>Sources: SCS's own manual for the DR-7800 (github.com/scsptc/Manual_DR-7800), of which comments name the heading,
 * and what a real PTC-II and PTC-IIe answered ({@code docs/PTC-II_Plan.md}). Nobody has tried this driver on a real
 * P4dragon yet. What that leaves open is listed in {@code docs/Drivers/P4dragon.md}.
 */
package com.pactorratt.alpha.modem.dragon;
