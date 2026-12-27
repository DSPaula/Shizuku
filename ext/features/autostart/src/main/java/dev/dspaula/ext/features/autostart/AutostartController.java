package dev.dspaula.ext.features.autostart;

import java.util.Objects;

/**
 * Coordinates Autostart preferences, boot events and persistent scheduling.
 *
 * <p>Server startup and retry execution belong to the scheduled Worker,
 * which delegates startup to the shared ShizukuStartOperation.</p>
 */
public final class AutostartController {

    private final AutostartPreferences preferences;
    private final AutostartScheduler scheduler;
    private final AutostartExecutionGate executionGate;
    private final AutostartComponentController componentController;

    public AutostartController(
            AutostartPreferences preferences,
            AutostartScheduler scheduler) {
        this(
                preferences,
                scheduler,
                new AutostartExecutionGate(),
                enabled -> { }
        );
    }

    public AutostartController(
            AutostartPreferences preferences,
            AutostartScheduler scheduler,
            AutostartExecutionGate executionGate) {
        this(
                preferences,
                scheduler,
                executionGate,
                enabled -> { }
        );
    }

    public AutostartController(
            AutostartPreferences preferences,
            AutostartScheduler scheduler,
            AutostartExecutionGate executionGate,
            AutostartComponentController componentController) {
        this.preferences = Objects.requireNonNull(preferences);
        this.scheduler = Objects.requireNonNull(scheduler);
        this.executionGate = Objects.requireNonNull(executionGate);
        this.componentController = Objects.requireNonNull(componentController);
    }

    /**
     * Reconciles the Android boot receiver with the persisted preference.
     * Must be called during application initialization.
     */
    public void reconcileComponentState() {
        componentController.setEnabled(preferences.isAutostartEnabled());
    }

    /**
     * Handles boot completion. Scheduling is deferred until user unlock.
     */
    public void onBootCompleted(boolean userUnlocked) {
        if (!userUnlocked) {
            return;
        }

        if (AutostartPolicy.shouldEnqueueAfterBoot(
                true,
                true,
                preferences.isAutostartEnabled(),
                preferences.getManualStopAtMillis())) {
            scheduler.enqueueUniqueStart();
        }
    }

    /**
     * Applies an explicit user preference change.
     */
    public void setAutostartEnabled(boolean enabled, boolean userUnlocked) {
        preferences.setAutostartEnabled(enabled);
        componentController.setEnabled(enabled);

        if (!enabled) {
            scheduler.cancelPendingStart();
            return;
        }

        if (userUnlocked
                && !AutostartPolicy.isManualStopActive(
                        preferences.getManualStopAtMillis())) {
            scheduler.enqueueUniqueStart();
        }
    }

    /**
     * Records a manual start request without scheduling a second startup.
     *
     * <p>The Manager may already be executing its legacy Root or Wireless
     * ADB startup flow. This method clears manual-stop suppression and
     * cancels pending automatic work without launching a competing Worker.</p>
     */
    public void onManualStartRequested() {
        preferences.clearManualStop();
        executionGate.clearExternalBinderAvailable();
        scheduler.cancelPendingStart();
    }

    /**
     * Returns whether automatic startup is enabled.
     */
    public boolean isAutostartEnabled() {
        return preferences.isAutostartEnabled();
    }

    /**
     * Starts Shizuku on explicit user request, replacing pending work.
     */
    public void onExplicitStart() {
        preferences.clearManualStop();
        executionGate.clearExternalBinderAvailable();
        scheduler.enqueueExplicitStart();
    }

    /**
     * Handles Binder becoming available independently of this Autostart
     * operation. Pending work is cancelled only if our own operation has
     * not already started.
     */
    public void onBinderAvailableExternally() {
        preferences.clearManualStop();
        if (executionGate.markExternalBinderAvailable()) {
            scheduler.cancelPendingStart();
        }
    }

    /**
     * Persists manual-stop suppression and cancels pending automatic work.
     */
    public void onManualStop(long timestampMillis) {
        if (timestampMillis <= 0L) {
            throw new IllegalArgumentException(
                    "Manual-stop timestamp must be positive");
        }

        preferences.recordManualStop(timestampMillis);
        scheduler.cancelPendingStart();
    }

    /**
     * Clears only manual-stop suppression after a synchronous exit-request failure.
     * Does not alter the execution gate or reschedule automatic work.
     */
    public void onManualStopRequestFailed() {
        preferences.clearManualStop();
    }
}
