package dev.dspaula.ext.core.result;

import java.util.Objects;

/**
 * Describes an error produced by an extension operation.
 */
public final class OperationError {

    private final String code;
    private final String message;
    private final Throwable cause;

    public OperationError(String code, String message) {
        this(code, message, null);
    }

    public OperationError(String code, String message, Throwable cause) {
        this.code = requireText(code, "code");
        this.message = requireText(message, "message");
        this.cause = cause;
    }

    private static String requireText(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");

        if (value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    fieldName + " must not be empty"
            );
        }

        return value.trim();
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public Throwable getCause() {
        return cause;
    }
}
