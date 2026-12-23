/**
 * What PactorRATT asks of a modem, whatever its make. Each modem has a driver in a package of its own
 * below this one, and nothing outside that package may know how the modem works:
 * {@code ModemBoundaryTest} fails the build if it does. See {@code docs/Modem_Driver_API.md}.
 */
package com.pactorratt.alpha.modem;
