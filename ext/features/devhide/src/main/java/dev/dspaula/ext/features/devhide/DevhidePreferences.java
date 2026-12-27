package dev.dspaula.ext.features.devhide;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Set;

public interface DevhidePreferences {

    @NonNull
    Set<String> getTargetPackages();
    void setTargetPackages(@NonNull Set<String> packages);

    boolean isHideDevOptionsEnabled();
    void setHideDevOptionsEnabled(boolean enabled);

    boolean isHideAdbEnabled();
    void setHideAdbEnabled(boolean enabled);

    boolean isAutoWatchEnabled();
    void setAutoWatchEnabled(boolean enabled);

    boolean isCurrentlyHidden();
    @Nullable
    String getHiddenForPackage();
    int getSavedDevOptionsValue();
    int getSavedAdbValue();

    void saveHiddenSnapshot(
            @NonNull String packageName,
            int savedDevOptionsValue,
            int savedAdbValue);

    void clearHiddenSnapshot();
}
