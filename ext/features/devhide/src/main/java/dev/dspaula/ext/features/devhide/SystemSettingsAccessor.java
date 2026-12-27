package dev.dspaula.ext.features.devhide;

import androidx.annotation.NonNull;

public interface SystemSettingsAccessor {
    boolean hasWriteSecureSettingsPermission();
    int getGlobalInt(@NonNull String name, int defaultValue);
    boolean putGlobalInt(@NonNull String name, int value);
}
