package dev.dspaula.ext.features.devhide;

import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

/**
 * Explicitly hides and restores Developer Options / ADB global flags with snapshot safety.
 */
public final class DevhideController {

    private static final String LOG_TAG = "Devhide";

    public static final class ActionResult {
        private final boolean success;
        private final boolean changed;
        @Nullable
        private final String errorCode;
        @Nullable
        private final String message;

        private ActionResult(
                boolean success,
                boolean changed,
                @Nullable String errorCode,
                @Nullable String message) {
            this.success = success;
            this.changed = changed;
            this.errorCode = errorCode;
            this.message = message;
        }

        public static ActionResult changed() {
            return new ActionResult(true, true, null, null);
        }

        public static ActionResult unchanged() {
            return new ActionResult(true, false, null, null);
        }

        public static ActionResult failure(@NonNull String code, @NonNull String message) {
            return new ActionResult(false, false, code, message);
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isChanged() {
            return changed;
        }

        @Nullable
        public String getErrorCode() {
            return errorCode;
        }

        @Nullable
        public String getMessage() {
            return message;
        }
    }

    private final DevhidePreferences preferences;
    private final SystemSettingsAccessor settingsAccessor;
    @Nullable
    private final DiagnosticLog diagnosticLog;

    public DevhideController(
            @NonNull DevhidePreferences preferences,
            @NonNull SystemSettingsAccessor settingsAccessor,
            @Nullable DiagnosticLog diagnosticLog) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.settingsAccessor = Objects.requireNonNull(settingsAccessor, "settingsAccessor");
        this.diagnosticLog = diagnosticLog;
    }

    public boolean isHidden() {
        return preferences.isCurrentlyHidden();
    }

    public boolean hasPermission() {
        return settingsAccessor.hasWriteSecureSettingsPermission();
    }

    public synchronized void reconcileStaleSnapshot() {
        if (!preferences.isCurrentlyHidden()) {
            return;
        }
        int devVal = settingsAccessor.getGlobalInt(
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0);
        int adbVal = settingsAccessor.getGlobalInt(
                Settings.Global.ADB_ENABLED, 0);
        int savedDev = preferences.getSavedDevOptionsValue();
        int savedAdb = preferences.getSavedAdbValue();
        boolean devRestored = savedDev < 0 || devVal == savedDev;
        boolean adbRestored = savedAdb < 0 || adbVal == savedAdb;
        if (devRestored && adbRestored) {
            preferences.clearHiddenSnapshot();
        }
    }

    @NonNull
    public synchronized ActionResult hideForPackage(@NonNull String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        if (preferences.isCurrentlyHidden()) {
            return ActionResult.unchanged();
        }

        boolean hideDev = preferences.isHideDevOptionsEnabled();
        boolean hideAdb = preferences.isHideAdbEnabled();
        if (!hideDev && !hideAdb) {
            return ActionResult.failure(
                    "NO_FLAGS_SELECTED",
                    "Select at least Developer options or ADB debugging to hide.");
        }

        if (!settingsAccessor.hasWriteSecureSettingsPermission()) {
            return ActionResult.failure(
                    "MISSING_PERMISSION",
                    "WRITE_SECURE_SETTINGS permission is required.");
        }

        try {
            int currentDev = settingsAccessor.getGlobalInt(
                    Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0);
            int currentAdb = settingsAccessor.getGlobalInt(
                    Settings.Global.ADB_ENABLED, 0);

            int snapshotDev = (hideDev && currentDev != 0) ? currentDev : -1;
            int snapshotAdb = (hideAdb && currentAdb != 0) ? currentAdb : -1;

            if (snapshotDev < 0 && snapshotAdb < 0) {
                log("Requested hide for " + packageName + ", but selected flags are already 0.");
                return ActionResult.unchanged();
            }

            // Persist snapshot BEFORE mutating system globals so restore always knows original values.
            preferences.saveHiddenSnapshot(packageName, snapshotDev, snapshotAdb);

            if (snapshotDev >= 0) {
                settingsAccessor.putGlobalInt(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0);
            }
            if (snapshotAdb >= 0) {
                settingsAccessor.putGlobalInt(Settings.Global.ADB_ENABLED, 0);
            }

            log("Paused flags for " + packageName
                    + " (dev=" + (snapshotDev >= 0)
                    + ", adb=" + (snapshotAdb >= 0) + ").");
            return ActionResult.changed();

        } catch (SecurityException secEx) {
            preferences.clearHiddenSnapshot();
            log("Failed to hide flags (SecurityException): " + secEx.getMessage());
            return ActionResult.failure(
                    "SECURITY_EXCEPTION",
                    secEx.getMessage() != null ? secEx.getMessage() : "Permission denied.");
        }
    }

    @NonNull
    public synchronized ActionResult restoreIfHidden(@NonNull String reason) {
        Objects.requireNonNull(reason, "reason");
        if (!preferences.isCurrentlyHidden()) {
            return ActionResult.unchanged();
        }

        if (!settingsAccessor.hasWriteSecureSettingsPermission()) {
            return ActionResult.failure(
                    "MISSING_PERMISSION",
                    "WRITE_SECURE_SETTINGS permission is required to restore.");
        }

        int savedDev = preferences.getSavedDevOptionsValue();
        int savedAdb = preferences.getSavedAdbValue();

        try {
            if (savedDev >= 0) {
                settingsAccessor.putGlobalInt(
                        Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, savedDev);
            }
            if (savedAdb >= 0) {
                settingsAccessor.putGlobalInt(
                        Settings.Global.ADB_ENABLED, savedAdb);
            }
            preferences.clearHiddenSnapshot();
            log("Restored flags (" + reason + ").");
            return ActionResult.changed();

        } catch (SecurityException secEx) {
            log("Failed to restore flags: " + secEx.getMessage());
            return ActionResult.failure(
                    "SECURITY_EXCEPTION",
                    secEx.getMessage() != null ? secEx.getMessage() : "Permission denied.");
        }
    }

    private void log(String message) {
        if (diagnosticLog != null) {
            diagnosticLog.log(LOG_TAG, message);
        }
    }
}
