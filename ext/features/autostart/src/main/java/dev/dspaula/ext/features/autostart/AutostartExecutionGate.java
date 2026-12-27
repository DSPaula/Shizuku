package dev.dspaula.ext.features.autostart;

/**
 * Serializes Autostart startup attempts against externally observed Binder
 * availability.
 *
 * <p>The application composition must inject the same instance into the
 * controller and WorkerFactory.</p>
 */
public final class AutostartExecutionGate {

    public enum Decision {
        START,
        EXTERNAL_BINDER_AVAILABLE,
        OPERATION_IN_PROGRESS
    }

    private boolean operationRunning;
    private boolean externalBinderAvailable;

    public synchronized Decision tryBeginOperation() {
        if (externalBinderAvailable) {
            return Decision.EXTERNAL_BINDER_AVAILABLE;
        }

        if (operationRunning) {
            return Decision.OPERATION_IN_PROGRESS;
        }

        operationRunning = true;
        return Decision.START;
    }

    public synchronized void finishOperation() {
        operationRunning = false;
    }

    /**
     * Marks Binder as externally available only when no own startup
     * operation is currently running.
     *
     * @return true when pending automatic work may safely be cancelled
     */
    public synchronized boolean markExternalBinderAvailable() {
        if (operationRunning) {
            return false;
        }

        externalBinderAvailable = true;
        return true;
    }

    public synchronized void clearExternalBinderAvailable() {
        externalBinderAvailable = false;
    }

    public synchronized boolean isOperationRunning() {
        return operationRunning;
    }

    public synchronized boolean isExternalBinderAvailable() {
        return externalBinderAvailable;
    }
}
