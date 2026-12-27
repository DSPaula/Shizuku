package dev.dspaula.ext.features.autostart;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.work.Configuration;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.testing.WorkManagerTestInitHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.dspaula.ext.core.start.StartResult;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AutostartWorkerIntegrationTest {

    private Context context;
    private WorkManager workManager;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
    }

    private void initialize(ShizukuStartOperation operation) {
        AutostartWorkerFactory factory = new AutostartWorkerFactory(
                () -> operation);

        Configuration configuration = new Configuration.Builder()
                .setWorkerFactory(factory)
                .build();

        WorkManagerTestInitHelper.initializeTestWorkManager(
                context,
                configuration,
                WorkManagerTestInitHelper.ExecutorsMode.LEGACY_OVERRIDE_WITH_SYNCHRONOUS_EXECUTORS);

        workManager = WorkManager.getInstance(context);
    }

    @After
    public void tearDown() throws Exception {
        if (workManager != null) {
            workManager.cancelAllWork()
                    .getResult()
                    .get(10, TimeUnit.SECONDS);
            WorkManagerTestInitHelper.closeWorkDatabase();
        }
    }

    private WorkInfo awaitTerminalState(UUID id) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {
            WorkInfo info = workManager.getWorkInfoById(id)
                    .get(2, TimeUnit.SECONDS);

            if (info != null && info.getState().isFinished()) {
                return info;
            }

            Thread.sleep(20);
        }

        fail("El Worker no alcanzó un estado terminal dentro del límite");
        throw new AssertionError("Unreachable");
    }

    @Test
    public void operationCancellationProducesCancelledWorkState()
            throws Exception {
        initialize(signal -> StartResult.cancelled());

        OneTimeWorkRequest request =
                new OneTimeWorkRequest.Builder(AutostartWorker.class).build();

        workManager.enqueue(request).getResult().get(5, TimeUnit.SECONDS);

        WorkInfo result = awaitTerminalState(request.getId());

        assertEquals(WorkInfo.State.CANCELLED, result.getState());
    }

    @Test
    public void externalCancellationPropagatesToOperationSignal()
            throws Exception {
        CountDownLatch operationStarted = new CountDownLatch(1);
        CountDownLatch signalCancelled = new CountDownLatch(1);

        ShizukuStartOperation operation = signal -> {
            operationStarted.countDown();

            while (!signal.isCanceled()) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

            if (signal.isCanceled()) {
                signalCancelled.countDown();
            }

            return StartResult.cancelled();
        };

        initialize(operation);

        OneTimeWorkRequest request =
                new OneTimeWorkRequest.Builder(AutostartWorker.class).build();

        workManager.enqueue(request).getResult().get(5, TimeUnit.SECONDS);

        assertTrue("La operación no comenzó",
                operationStarted.await(5, TimeUnit.SECONDS));

        workManager.cancelWorkById(request.getId())
                .getResult()
                .get(5, TimeUnit.SECONDS);

        assertTrue("onStopped() no propagó CancellationSignal",
                signalCancelled.await(5, TimeUnit.SECONDS));

        WorkInfo result = awaitTerminalState(request.getId());

        assertEquals(WorkInfo.State.CANCELLED, result.getState());
    }
}
