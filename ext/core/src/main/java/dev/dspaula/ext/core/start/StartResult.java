package dev.dspaula.ext.core.start;

import java.util.Objects;

import dev.dspaula.ext.core.result.OperationError;

/**
 * Immutable result of a Shizuku start operation.
 *
 * <p>Failure results must contain an error. Successful and cancelled
 * results must not contain one.</p>
 */
public final class StartResult {

    public enum Status {
        STARTED,
        ALREADY_RUNNING,
        RETRYABLE_FAILURE,
        PERMANENT_FAILURE,
        CANCELLED
    }

    private final Status status;
    private final OperationError error;

    private StartResult(Status status, OperationError error) {
        this.status = Objects.requireNonNull(status, "status");

        if ((status == Status.RETRYABLE_FAILURE
                || status == Status.PERMANENT_FAILURE) && error == null) {
            throw new IllegalArgumentException(
                    "Failure results require an OperationError");
        }

        if ((status == Status.STARTED
                || status == Status.ALREADY_RUNNING
                || status == Status.CANCELLED) && error != null) {
            throw new IllegalArgumentException(
                    "This result status must not contain an OperationError");
        }

        this.error = error;
    }

    public static StartResult started() {
        return new StartResult(Status.STARTED, null);
    }

    public static StartResult alreadyRunning() {
        return new StartResult(Status.ALREADY_RUNNING, null);
    }

    public static StartResult retryableFailure(OperationError error) {
        return new StartResult(
                Status.RETRYABLE_FAILURE,
                Objects.requireNonNull(error, "error"));
    }

    public static StartResult permanentFailure(OperationError error) {
        return new StartResult(
                Status.PERMANENT_FAILURE,
                Objects.requireNonNull(error, "error"));
    }

    /**
     * Represents an operation intentionally terminated by cancellation.
     *
     * <p>Cancellation is not an operational failure and therefore carries
     * no OperationError.</p>
     */
    public static StartResult cancelled() {
        return new StartResult(Status.CANCELLED, null);
    }

    public Status getStatus() {
        return status;
    }

    /**
     * Returns the failure details, or null when the result is not a failure.
     */
    public OperationError getError() {
        return error;
    }
}
