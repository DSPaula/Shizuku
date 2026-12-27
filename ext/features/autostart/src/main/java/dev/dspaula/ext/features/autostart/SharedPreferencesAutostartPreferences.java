package dev.dspaula.ext.features.autostart;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Persistent credential-protected preferences for Autostart.
 *
 * <p>Enabling Autostart and clearing manual-stop suppression are performed
 * atomically in the same SharedPreferences editor transaction.</p>
 */
public final class SharedPreferencesAutostartPreferences
        implements AutostartPreferences {

    public static final String PREFERENCES_NAME = "autostart_prefs";

    public static final String KEY_AUTOSTART_ENABLED = "autostart_enabled";
    public static final String KEY_MANUAL_STOP_AT = "manual_stop_at";

    private final SharedPreferences preferences;

    public SharedPreferencesAutostartPreferences(
            @NonNull SharedPreferences preferences) {
        this.preferences = Objects.requireNonNull(
                preferences, "preferences");
    }

    @Override
    public boolean isAutostartEnabled() {
        return preferences.getBoolean(KEY_AUTOSTART_ENABLED, false);
    }

    @Override
    public void setAutostartEnabled(boolean enabled) {
        SharedPreferences.Editor editor = preferences.edit()
                .putBoolean(KEY_AUTOSTART_ENABLED, enabled);

        if (enabled) {
            editor.remove(KEY_MANUAL_STOP_AT);
        }

        editor.apply();
    }

    @Override
    public long getManualStopAtMillis() {
        return preferences.getLong(KEY_MANUAL_STOP_AT, 0L);
    }

    @Override
    public void recordManualStop(long timestampMillis) {
        if (timestampMillis <= 0L) {
            throw new IllegalArgumentException(
                    "Manual-stop timestamp must be positive");
        }

        preferences.edit()
                .putLong(KEY_MANUAL_STOP_AT, timestampMillis)
                .apply();
    }

    @Override
    public void clearManualStop() {
        preferences.edit()
                .remove(KEY_MANUAL_STOP_AT)
                .apply();
    }
}
