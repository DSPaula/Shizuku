package dev.dspaula.ext.features.autostart;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.ListenableWorker;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

public final class WorkManagerWatchdogScheduler implements WatchdogScheduler {

    private final WorkManager workManager;
    private final Class<? extends ListenableWorker> workerClass;

    public WorkManagerWatchdogScheduler(
            @NonNull Context context,
            @NonNull Class<? extends ListenableWorker> workerClass) {
        Context appContext = Objects.requireNonNull(context).getApplicationContext();
        this.workManager = WorkManager.getInstance(appContext);
        this.workerClass = Objects.requireNonNull(workerClass);
    }

    @Override
    public void schedulePeriodic() {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                workerClass,
                WatchdogPolicy.PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES)
                .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        AutostartPolicy.retryDelayMillis(0),
                        TimeUnit.MILLISECONDS)
                .build();

        workManager.enqueueUniquePeriodicWork(
                WatchdogPolicy.UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request);
    }

    @Override
    public void scheduleRecovery() {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(workerClass)
                .setInitialDelay(
                        WatchdogPolicy.RECOVERY_INITIAL_DELAY_MILLIS,
                        TimeUnit.MILLISECONDS)
                .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        AutostartPolicy.retryDelayMillis(0),
                        TimeUnit.MILLISECONDS)
                .build();

        workManager.enqueueUniqueWork(
                WatchdogPolicy.UNIQUE_RECOVERY_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request);
    }

    @Override
    public void cancelAll() {
        workManager.cancelUniqueWork(WatchdogPolicy.UNIQUE_PERIODIC_WORK_NAME);
        workManager.cancelUniqueWork(WatchdogPolicy.UNIQUE_RECOVERY_WORK_NAME);
    }
}
