package dev.dspaula.ext.features.network;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * SharedPreferences implementation of NetworkPreferences.
 *
 * <p>TCP configuration is independent of Wireless TLS identity and pairing
 * state. Remembering a port never enables a TCP listener.</p>
 */
public final class SharedPreferencesNetworkPreferences
        implements NetworkPreferences {

    public static final String PREFERENCES_NAME = "network_prefs";

    public static final String KEY_TCP_MODE_ENABLED = "tcp_mode_enabled";
    public static final String KEY_LAST_TCP_PORT = "last_tcp_port";

    private final SharedPreferences preferences;

    public SharedPreferencesNetworkPreferences(
            @NonNull SharedPreferences preferences) {
        this.preferences = Objects.requireNonNull(
                preferences, "preferences");
    }

    @Override
    public boolean isTcpModeEnabled() {
        return preferences.getBoolean(KEY_TCP_MODE_ENABLED, false);
    }

    @Override
    public void setTcpModeEnabled(boolean enabled) {
        preferences.edit()
                .putBoolean(KEY_TCP_MODE_ENABLED, enabled)
                .apply();
    }

    @Override
    public int getLastAuthenticatedTcpPort() {
        int port = preferences.getInt(KEY_LAST_TCP_PORT, 0);
        return isValidPort(port) ? port : 0;
    }

    @Override
    public void setLastAuthenticatedTcpPort(int port) {
        if (!isValidPort(port)) {
            throw new IllegalArgumentException(
                    "TCP port must be between 1 and 65535");
        }

        preferences.edit()
                .putInt(KEY_LAST_TCP_PORT, port)
                .apply();
    }

    @Override
    public void clearLastAuthenticatedTcpPort() {
        preferences.edit()
                .remove(KEY_LAST_TCP_PORT)
                .apply();
    }

    private static boolean isValidPort(int port) {
        return port >= 1 && port <= 65535;
    }
}
