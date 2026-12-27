package dev.dspaula.ext.features.autostart;

/**
 * Persistence contract for Autostart user preferences and manual-stop state.
 *
 * <p>The implementation must persist these values across process termination
 * and device reboot. Credential-protected storage is sufficient because
 * Autostart runs after user unlock.</p>
 *
 * <p>This contract does not schedule work or start the Shizuku server.</p>
 */
public interface AutostartPreferences {

    /**
     * Returns whether automatic startup after boot is enabled.
     */
    boolean isAutostartEnabled();

    /**
     * Enables or disables automatic startup.
     *
     * <p>Explicitly enabling Autostart also clears any manual-stop marker.
     * Disabling Autostart does not create a manual-stop marker.</p>
     */
    void setAutostartEnabled(boolean enabled);

    /**
     * Returns the persisted manual-stop timestamp.
     *
     * @return timestamp in milliseconds, or zero when no manual stop is active
     */
    long getManualStopAtMillis();

    /**
     * Records that the user explicitly stopped Shizuku.
     *
     * @param timestampMillis timestamp in milliseconds
     */
    void recordManualStop(long timestampMillis);

    /**
     * Clears manual-stop suppression after an explicit user re-enable.
     */
    void clearManualStop();
}
