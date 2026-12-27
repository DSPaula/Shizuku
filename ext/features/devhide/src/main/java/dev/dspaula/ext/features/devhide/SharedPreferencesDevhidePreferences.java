package dev.dspaula.ext.features.devhide;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class SharedPreferencesDevhidePreferences implements DevhidePreferences {

    public static final String PREFERENCES_NAME = "devhide_prefs";

    private static final String KEY_TARGET_PACKAGES = "target_packages";
    private static final String KEY_HIDE_DEV_OPTIONS = "hide_dev_options";
    private static final String KEY_HIDE_ADB = "hide_adb";
    private static final String KEY_AUTO_WATCH = "auto_watch";
    private static final String KEY_CURRENTLY_HIDDEN = "currently_hidden";
    private static final String KEY_HIDDEN_FOR_PACKAGE = "hidden_for_package";
    private static final String KEY_SAVED_DEV_VALUE = "saved_dev_value";
    private static final String KEY_SAVED_ADB_VALUE = "saved_adb_value";

    private final SharedPreferences preferences;

    public SharedPreferencesDevhidePreferences(@NonNull SharedPreferences preferences) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
    }

    @NonNull
    @Override
    public Set<String> getTargetPackages() {
        Set<String> stored = preferences.getStringSet(KEY_TARGET_PACKAGES, null);
        if (stored == null || stored.isEmpty()) {
            return Collections.emptySet();
        }
        return Collections.unmodifiableSet(new HashSet<>(stored));
    }

    @Override
    public void setTargetPackages(@NonNull Set<String> packages) {
        Objects.requireNonNull(packages, "packages");
        Set<String> cleaned = new HashSet<>();
        for (String pkg : packages) {
            if (pkg != null && !pkg.trim().isEmpty()) {
                cleaned.add(pkg.trim());
            }
        }
        preferences.edit().putStringSet(KEY_TARGET_PACKAGES, cleaned).apply();
    }

    @Override
    public boolean isHideDevOptionsEnabled() {
        return preferences.getBoolean(KEY_HIDE_DEV_OPTIONS, true);
    }

    @Override
    public void setHideDevOptionsEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_HIDE_DEV_OPTIONS, enabled).apply();
    }

    @Override
    public boolean isHideAdbEnabled() {
        return preferences.getBoolean(KEY_HIDE_ADB, false);
    }

    @Override
    public void setHideAdbEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_HIDE_ADB, enabled).apply();
    }

    @Override
    public boolean isAutoWatchEnabled() {
        return preferences.getBoolean(KEY_AUTO_WATCH, false);
    }

    @Override
    public void setAutoWatchEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_AUTO_WATCH, enabled).apply();
    }

    @Override
    public boolean isCurrentlyHidden() {
        return preferences.getBoolean(KEY_CURRENTLY_HIDDEN, false);
    }

    @Nullable
    @Override
    public String getHiddenForPackage() {
        return preferences.getString(KEY_HIDDEN_FOR_PACKAGE, null);
    }

    @Override
    public int getSavedDevOptionsValue() {
        return preferences.getInt(KEY_SAVED_DEV_VALUE, -1);
    }

    @Override
    public int getSavedAdbValue() {
        return preferences.getInt(KEY_SAVED_ADB_VALUE, -1);
    }

    @Override
    public void saveHiddenSnapshot(
            @NonNull String packageName,
            int savedDevOptionsValue,
            int savedAdbValue) {
        Objects.requireNonNull(packageName, "packageName");
        preferences.edit()
                .putBoolean(KEY_CURRENTLY_HIDDEN, true)
                .putString(KEY_HIDDEN_FOR_PACKAGE, packageName)
                .putInt(KEY_SAVED_DEV_VALUE, savedDevOptionsValue)
                .putInt(KEY_SAVED_ADB_VALUE, savedAdbValue)
                .apply();
    }

    @Override
    public void clearHiddenSnapshot() {
        preferences.edit()
                .putBoolean(KEY_CURRENTLY_HIDDEN, false)
                .remove(KEY_HIDDEN_FOR_PACKAGE)
                .remove(KEY_SAVED_DEV_VALUE)
                .remove(KEY_SAVED_ADB_VALUE)
                .apply();
    }
}
