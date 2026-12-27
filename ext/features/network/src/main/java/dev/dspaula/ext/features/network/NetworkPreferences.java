package dev.dspaula.ext.features.network;

/**
 * Persistence contract for Shizuku network transport preferences.
 *
 * <p>Classic TCP and Wireless TLS are independent transports. Enabling TCP
 * does not enable a listener; it only permits the start operation to attempt
 * an existing listener and authenticate through ADB.</p>
 *
 * <p>The remembered TCP port is updated only after successful ADB
 * authentication. It must be checked and authenticated again on every use.
 * Wireless pairing identity and mDNS endpoints are managed separately.</p>
 */
public interface NetworkPreferences {

    /**
     * Returns whether classic TCP transport is enabled by the user.
     */
    boolean isTcpModeEnabled();

    /**
     * Changes the user's classic TCP transport preference.
     *
     * <p>This must not open, enable or create a TCP listener.</p>
     */
    void setTcpModeEnabled(boolean enabled);

    /**
     * Returns the last TCP port that completed ADB authentication.
     *
     * @return valid TCP port, or zero when none has been authenticated
     */
    int getLastAuthenticatedTcpPort();

    /**
     * Persists a TCP port only after successful ADB authentication.
     *
     * @param port authenticated TCP port in the range 1–65535
     */
    void setLastAuthenticatedTcpPort(int port);

    /**
     * Clears the remembered TCP port.
     */
    void clearLastAuthenticatedTcpPort();
}
