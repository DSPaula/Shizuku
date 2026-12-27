package dev.dspaula.ext.features.updater;

import androidx.annotation.NonNull;

public interface UpdaterPreferences {
    @NonNull
    String getRepositorySlug();
    void setRepositorySlug(@NonNull String repositorySlug);

    boolean isIncludePrereleases();
    void setIncludePrereleases(boolean includePrereleases);

    long getLastCheckedAtMillis();
    void setLastCheckedAtMillis(long timestampMillis);

    @NonNull
    String getLastAvailableTag();
    void setLastAvailableTag(@NonNull String tag);
}
