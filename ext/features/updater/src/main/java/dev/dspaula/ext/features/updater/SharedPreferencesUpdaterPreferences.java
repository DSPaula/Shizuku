package dev.dspaula.ext.features.updater;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.regex.Pattern;

public final class SharedPreferencesUpdaterPreferences implements UpdaterPreferences {

    public static final String PREFERENCES_NAME = "updater_prefs";
    public static final String KEY_REPOSITORY_SLUG = "repository_slug";
    public static final String KEY_INCLUDE_PRERELEASES = "include_prereleases";
    public static final String KEY_LAST_CHECKED_AT = "last_checked_at";
    public static final String KEY_LAST_AVAILABLE_TAG = "last_available_tag";

    private static final Pattern SLUG_PATTERN =
            Pattern.compile("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$");

    private final SharedPreferences preferences;

    public SharedPreferencesUpdaterPreferences(@NonNull SharedPreferences preferences) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
    }

    public static boolean isValidRepositorySlug(String slug) {
        return slug != null && SLUG_PATTERN.matcher(slug.trim()).matches();
    }

    @NonNull
    @Override
    public String getRepositorySlug() {
        return preferences.getString(KEY_REPOSITORY_SLUG, "").trim();
    }

    @Override
    public void setRepositorySlug(@NonNull String repositorySlug) {
        Objects.requireNonNull(repositorySlug, "repositorySlug");
        String trimmed = repositorySlug.trim();
        if (!trimmed.isEmpty() && !isValidRepositorySlug(trimmed)) {
            throw new IllegalArgumentException("Repository must have format owner/repo");
        }
        preferences.edit().putString(KEY_REPOSITORY_SLUG, trimmed).apply();
    }

    @Override
    public boolean isIncludePrereleases() {
        return preferences.getBoolean(KEY_INCLUDE_PRERELEASES, false);
    }

    @Override
    public void setIncludePrereleases(boolean includePrereleases) {
        preferences.edit().putBoolean(KEY_INCLUDE_PRERELEASES, includePrereleases).apply();
    }

    @Override
    public long getLastCheckedAtMillis() {
        return preferences.getLong(KEY_LAST_CHECKED_AT, 0L);
    }

    @Override
    public void setLastCheckedAtMillis(long timestampMillis) {
        preferences.edit().putLong(KEY_LAST_CHECKED_AT, Math.max(0L, timestampMillis)).apply();
    }

    @NonNull
    @Override
    public String getLastAvailableTag() {
        return preferences.getString(KEY_LAST_AVAILABLE_TAG, "");
    }

    @Override
    public void setLastAvailableTag(@NonNull String tag) {
        Objects.requireNonNull(tag, "tag");
        preferences.edit().putString(KEY_LAST_AVAILABLE_TAG, tag.trim()).apply();
    }
}
