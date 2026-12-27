package dev.dspaula.ext.runtime.start.adb;

/**
 * Describes an ADB authentication or server-launch failure.
 */
public final class AdbOperationException extends Exception {

    private final String code;
    private final boolean retryable;

    public AdbOperationException(
            String code,
            String message,
            boolean retryable) {
        super(message);
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("code must not be empty");
        }
        if (message == null || message.trim().isEmpty()) {
            throw new IllegalArgumentException("message must not be empty");
        }
        this.code = code.trim();
        this.retryable = retryable;
    }

    public AdbOperationException(
            String code,
            String message,
            boolean retryable,
            Throwable cause) {
        super(message, cause);
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("code must not be empty");
        }
        if (message == null || message.trim().isEmpty()) {
            throw new IllegalArgumentException("message must not be empty");
        }
        this.code = code.trim();
        this.retryable = retryable;
    }

    public String getCode() {
        return code;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
