package dev.dspaula.ext.features.devhide;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

import androidx.annotation.NonNull;

import java.util.Objects;

public final class AndroidSystemSettingsAccessor implements SystemSettingsAccessor {

    private final Context context;

    public AndroidSystemSettingsAccessor(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
    }

    @Override
    public boolean hasWriteSecureSettingsPermission() {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public int getGlobalInt(@NonNull String name, int defaultValue) {
        return Settings.Global.getInt(context.getContentResolver(), name, defaultValue);
    }

    @Override
    public boolean putGlobalInt(@NonNull String name, int value) {
        return Settings.Global.putInt(context.getContentResolver(), name, value);
    }
}
