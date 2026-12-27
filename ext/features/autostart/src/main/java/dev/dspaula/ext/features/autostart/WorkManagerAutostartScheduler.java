package dev.dspaula.ext.features.autostart;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.ListenableWorker;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * WorkManager-backed implementation of AutostartScheduler.
 *
 * <p>The Worker must enforce AutostartPolicy.MAX_ATTEMPTS through
 * getRunAttemptCount(). Result.retry() delegates exponential timing
 * to WorkManager.</p>
 */
public final class WorkManagerAutostartScheduler implements AutostartScheduler {

    private final WorkManager workManager;
    private final Class<? extends ListenableWorker> workerClass;

    public WorkManagerAutostartScheduler(
            @NonNull Context context,
            @NonNull Class<? extends ListenableWorker> workerClass) {
        Context appContext = Objects.requireNonNull(context)
                .getApplicationContext();
        this.workManager = WorkManager.getInstance(appContext);
        this.workerClass = Objects.requireNonNull(workerClass);
    }

    @Override
    public void enqueueUniqueStart() {
        workManager.enqueueUniqueWork(
                AutostartPolicy.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                createRequest(workerClass));
    }

    @Override
    public void enqueueExplicitStart() {
        workManager.enqueueUniqueWork(
                AutostartPolicy.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                createRequest(workerClass));
    }

    @Override
    public void cancelPendingStart() {
        workManager.cancelUniqueWork(AutostartPolicy.UNIQUE_WORK_NAME);
    }

    static OneTimeWorkRequest createRequest(
            Class<? extends ListenableWorker> workerClass) {
        return new OneTimeWorkRequest.Builder(workerClass)
                .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        AutostartPolicy.retryDelayMillis(0),
                        TimeUnit.MILLISECONDS)
                .build();
    }
}
