package dev.dspaula.ext.features.network;

import java.util.Objects;

/**
 * Persists TCP endpoints only after successful ADB authentication.
 */
public final class TcpAuthenticationRecorder {

    private final NetworkPreferences preferences;

    public TcpAuthenticationRecorder(NetworkPreferences preferences) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
    }

    /**
     * Must be called only after the ADB authentication handshake succeeds.
     */
    public void onAuthenticationSucceeded(int authenticatedPort) {
        if (authenticatedPort < 1 || authenticatedPort > 65535) {
            throw new IllegalArgumentException("Invalid authenticated TCP port");
        }

        preferences.setLastAuthenticatedTcpPort(authenticatedPort);
    }
}
