package dev.dspaula.ext.features.autostart;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.dspaula.ext.core.result.OperationError;
import dev.dspaula.ext.core.start.StartResult;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

/**
 * Executes one bounded Autostart attempt on a WorkManager background thread.
 *
 * The operation is supplied by the application-owned runtime. This Worker
 * never creates or closes ShizukuRuntime or ShizukuClient.
 */
public final class AutostartWorker extends Worker {

    public static final String OUTPUT_ERROR_CODE = "autostart.error.code";
    public static final String OUTPUT_ERROR_MESSAGE = "autostart.error.message";

    private final AutostartOperationProvider operationProvider;
    private final AutostartExecutionGate executionGate;
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    private volatile CancellationSignal cancellationSignal;

    public AutostartWorker(
            @NonNull Context context,
            @NonNull WorkerParameters parameters,
            @NonNull AutostartOperationProvider operationProvider) {
        this(context, parameters, operationProvider,
                new AutostartExecutionGate());
    }

    public AutostartWorker(
            @NonNull Context context,
            @NonNull WorkerParameters parameters,
            @NonNull AutostartOperationProvider operationProvider,
            @NonNull AutostartExecutionGate executionGate) {
        super(context, parameters);
        this.operationProvider = Objects.requireNonNull(operationProvider);
        this.executionGate = Objects.requireNonNull(executionGate);
    }

    @NonNull
    @Override
    public Result doWork() {
        CancellationSignal signal = new CancellationSignal();
        cancellationSignal = signal;

        if (stopRequested.get() || isStopped()) {
            signal.cancel();
            return Result.failure();
        }

        AutostartExecutionGate.Decision decision =
                executionGate.tryBeginOperation();

        if (decision == AutostartExecutionGate.Decision.EXTERNAL_BINDER_AVAILABLE) {
            return Result.success();
        }

        if (decision == AutostartExecutionGate.Decision.OPERATION_IN_PROGRESS) {
            StartResult busy = StartResult.retryableFailure(
                    new OperationError(
                            "AUTOSTART_OPERATION_IN_PROGRESS",
                            "Another Autostart operation is already running"));
            return mapResult(busy, getRunAttemptCount());
        }

        try {
            if (stopRequested.get() || isStopped()) {
                signal.cancel();
                return Result.failure();
            }

            ShizukuStartOperation operation = Objects.requireNonNull(
                    operationProvider.getStartOperation(),
                    "Autostart operation provider returned null");

            StartResult startResult = Objects.requireNonNull(
                    operation.execute(signal),
                    "ShizukuStartOperation returned null");

            if (isStopped() || stopRequested.get() || signal.isCanceled()
                    || startResult.getStatus() == StartResult.Status.CANCELLED) {
                if (!isStopped()) {
                    WorkManager.getInstance(getApplicationContext())
                            .cancelWorkById(getId());
                }
                return Result.failure();
            }

            return mapResult(startResult, getRunAttemptCount());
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

    /**
     * Maps non-cancellation outcomes to WorkManager results.
     *
     * @param runAttemptCount WorkManager's zero-based attempt count
     */
    static Result mapResult(StartResult startResult, int runAttemptCount) {
        Objects.requireNonNull(startResult, "startResult");

        switch (startResult.getStatus()) {
            case STARTED:
            case ALREADY_RUNNING:
                return Result.success();

            case RETRYABLE_FAILURE:
                int completedAttempts = runAttemptCount + 1;
                if (AutostartPolicy.shouldRetry(
                        startResult.getStatus(), completedAttempts)) {
                    return Result.retry();
                }
                return failure(startResult);

            case PERMANENT_FAILURE:
                return failure(startResult);

            case CANCELLED:
                throw new IllegalArgumentException(
                        "CANCELLED must be handled through WorkManager");

            default:
                throw new IllegalStateException(
                        "Unsupported start result: " + startResult.getStatus());
        }
    }

    private static Result failure(StartResult startResult) {
        Data.Builder output = new Data.Builder();

        if (startResult.getError() != null) {
            output.putString(
                    OUTPUT_ERROR_CODE,
                    startResult.getError().getCode());
            output.putString(
                    OUTPUT_ERROR_MESSAGE,
                    startResult.getError().getMessage());
        }

        return Result.failure(output.build());
    }
}
