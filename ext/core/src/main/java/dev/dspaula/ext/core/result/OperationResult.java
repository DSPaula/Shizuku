package dev.dspaula.ext.core.result;

import java.util.Objects;

/**
 * Represents the outcome of an extension operation.
 */
public final class OperationResult {

    private final boolean successful;
    private final OperationError error;

    private OperationResult(boolean successful, OperationError error) {
        this.successful = successful;
        this.error = error;
    }

    public static OperationResult success() {
        return new OperationResult(true, null);
    }

    public static OperationResult failure(OperationError error) {
        return new OperationResult(
                false,
                Objects.requireNonNull(error, "error must not be null")
        );
    }

    public boolean isSuccessful() {
        return successful;
    }

    public boolean isFailure() {
        return !successful;
    }

    public OperationError getError() {
        return error;
    }
}
