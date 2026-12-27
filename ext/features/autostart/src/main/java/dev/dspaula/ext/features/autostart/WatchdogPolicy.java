package dev.dspaula.ext.features.autostart;

/**
 * Policy contract for explicit user-controlled Watchdog recovery.
 *
 * <p>Watchdog is opt-in (disabled by default) and strictly respects
 * manual stops: if the user explicitly stopped Shizuku, Watchdog must
 * never restart it automatically.</p>
 */
public final class WatchdogPolicy {

    public static final String UNIQUE_PERIODIC_WORK_NAME = "shizuku_watchdog_periodic";
    public static final String UNIQUE_RECOVERY_WORK_NAME = "shizuku_watchdog_recovery";

    public static final long PERIODIC_INTERVAL_MINUTES = 15L;
    public static final long RECOVERY_INITIAL_DELAY_MILLIS = 3_000L;

    private WatchdogPolicy() {
        throw new AssertionError("No instances");
    }

    public static boolean shouldRecover(
            boolean watchdogEnabled,
            boolean binderAlive,
            long manualStopAtMillis) {
        return watchdogEnabled
                && !binderAlive
                && !AutostartPolicy.isManualStopActive(manualStopAtMillis);
    }
}
