package dev.dspaula.ext.features.autostart;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

/**
 * Coordinates the explicit Watchdog toggle with Binder lifecycle transitions
 * and manual-stop suppression.
 */
public final class WatchdogController {

    private static final String LOG_TAG = "Watchdog";

    private final WatchdogPreferences watchdogPreferences;
    private final AutostartPreferences autostartPreferences;
    private final WatchdogScheduler scheduler;
    @Nullable
    private final DiagnosticLog diagnosticLog;

    private boolean observedBinderAlive;

    public WatchdogController(
            @NonNull WatchdogPreferences watchdogPreferences,
            @NonNull AutostartPreferences autostartPreferences,
            @NonNull WatchdogScheduler scheduler,
            @Nullable DiagnosticLog diagnosticLog) {
        this.watchdogPreferences = Objects.requireNonNull(watchdogPreferences);
        this.autostartPreferences = Objects.requireNonNull(autostartPreferences);
        this.scheduler = Objects.requireNonNull(scheduler);
        this.diagnosticLog = diagnosticLog;
    }

    public boolean isWatchdogEnabled() {
        return watchdogPreferences.isWatchdogEnabled();
    }

    public synchronized void reconcile(boolean binderCurrentlyAlive) {
        this.observedBinderAlive = binderCurrentlyAlive;
        if (watchdogPreferences.isWatchdogEnabled()) {
            scheduler.schedulePeriodic();
        } else {
            scheduler.cancelAll();
        }
    }

    public synchronized void setWatchdogEnabled(boolean enabled, boolean binderCurrentlyAlive) {
        this.observedBinderAlive = binderCurrentlyAlive;
        watchdogPreferences.setWatchdogEnabled(enabled);

        if (!enabled) {
            scheduler.cancelAll();
            log("Watchdog disabled by user.");
            return;
        }

        // Explicit user opt-in clears previous manual-stop suppression.
        autostartPreferences.clearManualStop();
        log("Watchdog enabled by user.");
        scheduler.schedulePeriodic();

        if (!binderCurrentlyAlive) {
            scheduler.scheduleRecovery();
        }
    }

    public synchronized void onBinderStateChanged(boolean binderAlive) {
        if (binderAlive) {
            if (!observedBinderAlive) {
                log("Shizuku Binder connected.");
            }
            observedBinderAlive = true;
            return;
        }

        boolean wasAlive = observedBinderAlive;
        observedBinderAlive = false;

        if (!wasAlive) {
            return;
        }

        log("Shizuku Binder disconnected.");

        if (!watchdogPreferences.isWatchdogEnabled()) {
            return;
        }

        if (AutostartPolicy.isManualStopActive(autostartPreferences.getManualStopAtMillis())) {
            log("Recovery skipped: Shizuku was stopped manually.");
            return;
        }

        log("Unexpected stop detected; scheduling Watchdog recovery.");
        scheduler.scheduleRecovery();
    }

    private void log(String message) {
        if (diagnosticLog != null) {
            diagnosticLog.log(LOG_TAG, message);
        }
    }
}
