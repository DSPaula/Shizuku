package dev.dspaula.ext.features.autostart;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Objects;

public final class SharedPreferencesWatchdogPreferences implements WatchdogPreferences {

    public static final String PREFERENCES_NAME = "watchdog_prefs";
    public static final String KEY_WATCHDOG_ENABLED = "watchdog_enabled";

    private final SharedPreferences preferences;

    public SharedPreferencesWatchdogPreferences(@NonNull SharedPreferences preferences) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
    }

    @Override
    public boolean isWatchdogEnabled() {
        return preferences.getBoolean(KEY_WATCHDOG_ENABLED, false);
    }

    @Override
    public void setWatchdogEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_WATCHDOG_ENABLED, enabled).apply();
    }
}
