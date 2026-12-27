package dev.dspaula.ext.features.autostart;

import android.content.Context;

import androidx.work.BackoffPolicy;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import androidx.work.testing.WorkManagerTestInitHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class WorkManagerAutostartSchedulerTest {

    private Context context;
    private WorkManager workManager;
    private WorkManagerAutostartScheduler scheduler;

    public static class TestWorker extends Worker {
        public TestWorker(Context context, WorkerParameters parameters) {
            super(context, parameters);
        }

        @Override
        public Result doWork() {
            return Result.retry();
        }
    }

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        WorkManagerTestInitHelper.initializeTestWorkManager(context);
        workManager = WorkManager.getInstance(context);
        scheduler = new WorkManagerAutostartScheduler(
                context, TestWorker.class);
    }

    @After
    public void tearDown() throws Exception {
        if (workManager != null) {
            try {
                workManager.cancelAllWork().getResult().get(5, TimeUnit.SECONDS);
            } finally {
                WorkManagerTestInitHelper.closeWorkDatabase();
            }
        }
    }

    private List<WorkInfo> uniqueWork() throws Exception {
        return workManager.getWorkInfosForUniqueWork(
                AutostartPolicy.UNIQUE_WORK_NAME).get(5, TimeUnit.SECONDS);
    }

    @Test
    public void keepDoesNotReplaceExistingUniqueWork() throws Exception {
        scheduler.enqueueUniqueStart();
        List<WorkInfo> first = uniqueWork();
        assertEquals(1, first.size());
        UUID originalId = first.get(0).getId();

        scheduler.enqueueUniqueStart();
        List<WorkInfo> second = uniqueWork();

        assertEquals(1, second.size());
        assertEquals(originalId, second.get(0).getId());
    }

    @Test
    public void replaceCreatesNewUniqueWork() throws Exception {
        scheduler.enqueueUniqueStart();

        List<WorkInfo> first = uniqueWork();
        assertEquals(1, first.size());
        UUID originalId = first.get(0).getId();

        scheduler.enqueueExplicitStart();

        List<WorkInfo> replaced = uniqueWork();

        assertEquals("REPLACE debe dejar una sola cadena de trabajo",
                1, replaced.size());
        assertNotEquals("REPLACE debe generar un nuevo trabajo",
                originalId, replaced.get(0).getId());
    }

    @Test
    public void cancelPendingStartCancelsUniqueWork() throws Exception {
        scheduler.enqueueUniqueStart();
        scheduler.cancelPendingStart();

        List<WorkInfo> infos = uniqueWork();

        assertFalse(infos.isEmpty());
        assertTrue(infos.stream().allMatch(
                info -> info.getState() == WorkInfo.State.CANCELLED));
    }

    @Test
    public void requestUsesExponentialBackoffStartingAtOneMinute() {
        androidx.work.OneTimeWorkRequest request =
                WorkManagerAutostartScheduler.createRequest(TestWorker.class);

        assertEquals(BackoffPolicy.EXPONENTIAL,
                request.getWorkSpec().backoffPolicy);
        assertEquals(60_000L,
                request.getWorkSpec().backoffDelayDuration);
        assertEquals(AutostartPolicy.retryDelayMillis(0),
                request.getWorkSpec().backoffDelayDuration);
    }
}
