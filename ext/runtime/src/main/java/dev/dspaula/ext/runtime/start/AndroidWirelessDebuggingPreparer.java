package dev.dspaula.ext.runtime.start;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.provider.Settings;

import androidx.annotation.NonNull;

import java.util.Objects;

import dev.dspaula.ext.runtime.start.adb.AdbOperationException;

/**
 * Enables adb_wifi_enabled when needed.
 *
 * It does not change development_settings_enabled, perform pairing,
 * or bypass Android's authorization of the current Wi-Fi network.
 */
public final class AndroidWirelessDebuggingPreparer
        implements WirelessDebuggingPreparer {

    private static final String ADB_WIFI_ENABLED = "adb_wifi_enabled";

    interface SettingsAccess {
        int readValue();
        boolean canWrite();
        boolean writeEnabled();
        boolean readbackReliable();
    }

    private final SettingsAccess settings;

    public AndroidWirelessDebuggingPreparer(@NonNull Context context) {
        this(new AndroidSettingsAccess(context));
    }

    AndroidWirelessDebuggingPreparer(@NonNull SettingsAccess settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public void prepare(@NonNull CancellationSignal cancellationSignal)
            throws AdbOperationException {
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        cancellationSignal.throwIfCanceled();

        int currentValue;
        try {
            currentValue = settings.readValue();
        } catch (RuntimeException exception) {
            currentValue = -1;
        }

        if (currentValue == 1) {
            return;
        }

        if (!settings.canWrite()) {
            // Android 17+ may redact the setting. A redacted zero is not proof
            // that Wireless Debugging is off, so let mDNS discovery make its attempt.
            if (!settings.readbackReliable()) {
                return;
            }

            throw new AdbOperationException(
                    "WRITE_SECURE_SETTINGS_REQUIRED",
                    "Wireless Debugging is off and Manager cannot write adb_wifi_enabled. "
                            + "Grant android.permission.WRITE_SECURE_SETTINGS once.",
                    false);
        }

        cancellationSignal.throwIfCanceled();

        final boolean written;
        try {
            written = settings.writeEnabled();
        } catch (SecurityException exception) {
            throw new AdbOperationException(
                    "WRITE_SECURE_SETTINGS_REQUIRED",
                    "Android refused the adb_wifi_enabled write. "
                            + "Grant android.permission.WRITE_SECURE_SETTINGS.",
                    false,
                    exception);
        } catch (RuntimeException exception) {
            throw new AdbOperationException(
                    "ADB_WIFI_ENABLE_FAILED",
                    "Could not request Android Wireless Debugging.",
                    true,
                    exception);
        }

        if (!written) {
            throw new AdbOperationException(
                    "ADB_WIFI_ENABLE_FAILED",
                    "Android did not accept the adb_wifi_enabled setting write.",
                    true);
        }

        if (settings.readbackReliable()) {
            int afterWrite;
            try {
                afterWrite = settings.readValue();
            } catch (RuntimeException exception) {
                afterWrite = -1;
            }

            if (afterWrite != 1) {
                throw new AdbOperationException(
                        "ADB_WIFI_ENABLE_REJECTED",
                        "Android did not keep Wireless Debugging enabled. "
                                + "Check that the current Wi-Fi network is authorized "
                                + "in the system Wireless Debugging settings.",
                        true);
            }
        }
    }

    private static final class AndroidSettingsAccess implements SettingsAccess {

        private final Context context;

        AndroidSettingsAccess(Context context) {
            Objects.requireNonNull(context, "context");
            Context app = context.getApplicationContext();
            this.context = app != null ? app : context;
        }

        @Override
        public int readValue() {
            return Settings.Global.getInt(
                    context.getContentResolver(),
                    ADB_WIFI_ENABLED,
                    0);
        }

        @Override
        public boolean canWrite() {
            return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                    == PackageManager.PERMISSION_GRANTED;
        }

        @Override
        public boolean writeEnabled() {
            return Settings.Global.putInt(
                    context.getContentResolver(),
                    ADB_WIFI_ENABLED,
                    1);
        }

        @Override
        public boolean readbackReliable() {
            return Build.VERSION.SDK_INT < 37;
        }
    }
}
