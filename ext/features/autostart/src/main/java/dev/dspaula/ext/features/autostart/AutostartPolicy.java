package dev.dspaula.ext.features.autostart;

import dev.dspaula.ext.core.start.StartResult;

/**
 * Policy contract for starting Shizuku automatically after device boot.
 *
 * <p>This policy belongs to Autostart. It does not execute ADB operations,
 * launch the server or observe Binder state. The feature delegates the actual
 * start sequence to the shared ShizukuStartOperation contract.</p>
 *
 * <p>Autostart is evaluated only after BOOT_COMPLETED and user unlock.
 * A manual stop suppresses automatic starts across subsequent reboots.
 * Explicitly enabling Autostart again must clear the manual-stop marker.</p>
 *
 * <p>Retry scheduling is bounded: one initial attempt followed by at most
 * five retries, with exponential delays of 1, 2, 4, 8 and 16 minutes.
 * Permanent failures and explicit cancellations must not be retried.</p>
 */
public final class AutostartPolicy {

    public static final String UNIQUE_WORK_NAME = "autostart_start";

    public static final int MAX_RETRIES = 5;
    public static final int MAX_ATTEMPTS = MAX_RETRIES + 1;

    private static final long[] RETRY_DELAYS_MILLIS = {
            60_000L,
            120_000L,
            240_000L,
            480_000L,
            960_000L
    };

    private AutostartPolicy() {
        throw new AssertionError("No instances");
    }

    /**
     * Determines whether the boot receiver may enqueue the unique start work.
     *
     * @param bootCompleted whether BOOT_COMPLETED has been received
     * @param userUnlocked whether the user's credential-protected storage is
     *                     available
     * @param enabled whether Autostart is enabled in user preferences
     * @param manualStopAtMillis persisted manual-stop timestamp; zero means
     *                           no manual-stop suppression is active
     */
    public static boolean shouldEnqueueAfterBoot(
            boolean bootCompleted,
            boolean userUnlocked,
            boolean enabled,
            long manualStopAtMillis) {

        return bootCompleted
                && userUnlocked
                && enabled
                && manualStopAtMillis <= 0L;
    }

    /**
     * Returns the delay before a retry.
     *
     * @param retryNumber zero-based retry number, from 0 through 4
     * @throws IllegalArgumentException when the retry number is outside
     *                                  the bounded retry policy
     */
    public static long retryDelayMillis(int retryNumber) {
        if (retryNumber < 0 || retryNumber >= RETRY_DELAYS_MILLIS.length) {
            throw new IllegalArgumentException(
                    "Retry number outside Autostart policy: " + retryNumber);
        }

        return RETRY_DELAYS_MILLIS[retryNumber];
    }

    /**
     * Returns whether another attempt is permitted.
     *
     * @param completedAttempts number of attempts already executed
     */
    public static boolean mayRetry(int completedAttempts) {
        return completedAttempts > 0 && completedAttempts < MAX_ATTEMPTS;
    }

    /**
     * Determines whether the result of a start attempt permits another retry.
     *
     * <p>Only RETRYABLE_FAILURE may be retried. Successful outcomes,
     * permanent failures and explicit cancellations terminate the cycle.</p>
     *
     * @param status result status returned by ShizukuStartOperation
     * @param completedAttempts number of attempts already executed
     */
    public static boolean shouldRetry(
            StartResult.Status status,
            int completedAttempts) {
        return status == StartResult.Status.RETRYABLE_FAILURE
                && mayRetry(completedAttempts);
    }

    /**
     * A manual stop suppresses automatic starts until the user explicitly
     * enables Autostart again and the preference layer clears the marker.
     */
    public static boolean isManualStopActive(long manualStopAtMillis) {
        return manualStopAtMillis > 0L;
    }
}
