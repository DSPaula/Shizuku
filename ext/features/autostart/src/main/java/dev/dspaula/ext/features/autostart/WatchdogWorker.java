package dev.dspaula.ext.features.autostart;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;
import dev.dspaula.ext.core.start.StartResult;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

/**
 * Bounded background recovery check executed on behalf of the explicit Watchdog.
 */
public final class WatchdogWorker extends Worker {

    private static final String LOG_TAG = "Watchdog";

    private final AutostartOperationProvider operationProvider;
    private final AutostartExecutionGate executionGate;
    private final AutostartPreferences autostartPreferences;
    private final WatchdogPreferences watchdogPreferences;
    @Nullable
    private final DiagnosticLog diagnosticLog;
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    private volatile CancellationSignal cancellationSignal;

    public WatchdogWorker(
            @NonNull Context context,
            @NonNull WorkerParameters parameters,
            @NonNull AutostartOperationProvider operationProvider,
            @NonNull AutostartExecutionGate executionGate,
            @NonNull AutostartPreferences autostartPreferences,
            @NonNull WatchdogPreferences watchdogPreferences,
            @Nullable DiagnosticLog diagnosticLog) {
        super(context, parameters);
        this.operationProvider = Objects.requireNonNull(operationProvider);
        this.executionGate = Objects.requireNonNull(executionGate);
        this.autostartPreferences = Objects.requireNonNull(autostartPreferences);
        this.watchdogPreferences = Objects.requireNonNull(watchdogPreferences);
        this.diagnosticLog = diagnosticLog;
    }

    @NonNull
    @Override
    public Result doWork() {
        if (!watchdogPreferences.isWatchdogEnabled()) {
            return Result.success();
        }

        if (AutostartPolicy.isManualStopActive(autostartPreferences.getManualStopAtMillis())) {
            log("Worker skipped recovery: manual stop suppression is active.");
            return Result.success();
        }

        CancellationSignal signal = new CancellationSignal();
        cancellationSignal = signal;

        if (stopRequested.get() || isStopped()) {
            signal.cancel();
            return Result.failure();
        }

        AutostartExecutionGate.Decision decision = executionGate.tryBeginOperation();
        if (decision == AutostartExecutionGate.Decision.EXTERNAL_BINDER_AVAILABLE) {
            return Result.success();
        }
        if (decision == AutostartExecutionGate.Decision.OPERATION_IN_PROGRESS) {
            log("Worker deferred: another start operation is already running.");
            return Result.retry();
        }

        try {
            if (stopRequested.get() || isStopped()
                    || AutostartPolicy.isManualStopActive(autostartPreferences.getManualStopAtMillis())) {
                signal.cancel();
                return Result.success();
            }

            ShizukuStartOperation operation = Objects.requireNonNull(
                    operationProvider.getStartOperation(),
                    "Watchdog operation provider returned null");

            StartResult startResult = Objects.requireNonNull(
                    operation.execute(signal),
                    "ShizukuStartOperation returned null");

            if (isStopped() || stopRequested.get() || signal.isCanceled()
                    || startResult.getStatus() == StartResult.Status.CANCELLED) {
                log("Worker recovery attempt cancelled.");
                return Result.failure();
            }

            switch (startResult.getStatus()) {
                case STARTED:
                    log("Watchdog restarted Shizuku successfully.");
                    return Result.success();
                case ALREADY_RUNNING:
                    return Result.success();
                case RETRYABLE_FAILURE:
                    if (startResult.getError() != null) {
                        log("Retryable error (" + startResult.getError().getCode()
                                + "): " + startResult.getError().getMessage());
                    }
                    return AutostartPolicy.shouldRetry(startResult.getStatus(), getRunAttemptCount() + 1)
                            ? Result.retry()
                            : Result.failure();
                case PERMANENT_FAILURE:
                    if (startResult.getError() != null) {
                        log("Permanent error (" + startResult.getError().getCode()
                                + "): " + startResult.getError().getMessage());
                    }
                    return Result.failure();
                default:
                    return Result.failure();
            }
        } finally {
            executionGate.finishOperation();
        }
    }

    @Override
    public void onStopped() {
        stopRequested.set(true);
        CancellationSignal signal = cancellationSignal;
        if (signal != null) {
            signal.cancel();
        }
        super.onStopped();
    }

    private void log(String message) {
        if (diagnosticLog != null) {
            diagnosticLog.log(LOG_TAG, message);
        }
    }
}
