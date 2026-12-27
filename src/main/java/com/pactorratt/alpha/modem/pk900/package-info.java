/**
 * The driver for the AEA PK-900 family in Host Mode. {@link com.pactorratt.alpha.modem.pk900.Pk900Modem} is
 * the way in. Nothing else here is used outside this package, except by tests.
 *
 * <ul>
 * <li>{@code Pk900ModemDriver} runs one connection, and {@code Pk900Link} follows what the TNC reports.
 * <li>{@code HostSession} and {@code HostFrameCodec} speak Host Mode. {@code OpmodeParser} and
 *     {@code LinkMessageParser} read the answers.
 * <li>{@code TncInitializer} reaches the TNC, checks it with {@code CompatChecker}, and sets it up.
 * <li>The windows are the TNC's own tools.
 * </ul>
 */
package com.pactorratt.alpha.modem.pk900;
