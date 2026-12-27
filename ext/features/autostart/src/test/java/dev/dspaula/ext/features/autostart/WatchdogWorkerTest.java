package dev.dspaula.ext.features.autostart;

import android.content.Context;

import androidx.work.ListenableWorker;
import androidx.work.testing.TestWorkerBuilder;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;
import dev.dspaula.ext.core.result.OperationError;
import dev.dspaula.ext.core.start.StartResult;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class WatchdogWorkerTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
    }

    private static final class FakeWatchdogPreferences implements WatchdogPreferences {
        boolean enabled;

        @Override
        public boolean isWatchdogEnabled() {
            return enabled;
        }

        @Override
        public void setWatchdogEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    private static final class FakeAutostartPreferences implements AutostartPreferences {
        long manualStopAtMillis;

        @Override
        public boolean isAutostartEnabled() {
            return false;
        }

        @Override
        public void setAutostartEnabled(boolean enabled) {
        }

        @Override
        public long getManualStopAtMillis() {
            return manualStopAtMillis;
        }

        @Override
        public void recordManualStop(long timestampMillis) {
            this.manualStopAtMillis = timestampMillis;
        }

        @Override
        public void clearManualStop() {
            this.manualStopAtMillis = 0L;
        }
    }

    private WatchdogWorker buildWorker(
            ShizukuStartOperation operation,
            AutostartExecutionGate gate,
            AutostartPreferences autostartPrefs,
            WatchdogPreferences watchdogPrefs,
            DiagnosticLog log) {
        AutostartWorkerFactory factory = new AutostartWorkerFactory(
                () -> operation,
                gate,
                autostartPrefs,
                watchdogPrefs,
                log
        );
        return TestWorkerBuilder.from(
                        context,
                        WatchdogWorker.class,
                        Executors.newSingleThreadExecutor())
                .setWorkerFactory(factory)
                .build();
    }

    @Test
    public void skipsRecoveryWhenWatchdogDisabledOrManualStopActive() {
        AtomicInteger executions = new AtomicInteger();
        ShizukuStartOperation op = signal -> {
            executions.incrementAndGet();
            return StartResult.started();
        };

        FakeWatchdogPreferences watchdogPrefs = new FakeWatchdogPreferences();
        FakeAutostartPreferences autostartPrefs = new FakeAutostartPreferences();
        DiagnosticLog log = new DiagnosticLog();

        WatchdogWorker disabledWorker = buildWorker(
                op, new AutostartExecutionGate(), autostartPrefs, watchdogPrefs, log);
        assertEquals(ListenableWorker.Result.success(), disabledWorker.doWork());
        assertEquals(0, executions.get());

        watchdogPrefs.enabled = true;
        autostartPrefs.recordManualStop(1000L);
        WatchdogWorker manualStopWorker = buildWorker(
                op, new AutostartExecutionGate(), autostartPrefs, watchdogPrefs, log);
        assertEquals(ListenableWorker.Result.success(), manualStopWorker.doWork());
        assertEquals(0, executions.get());
        assertTrue(log.formatAll().contains("manual stop suppression is active"));
    }

    @Test
    public void defersWithRetryWhenAnotherOperationIsInProgress() {
        AutostartExecutionGate gate = new AutostartExecutionGate();
        AutostartExecutionGate.Decision initialDecision = gate.tryBeginOperation();
        assertTrue(initialDecision != AutostartExecutionGate.Decision.EXTERNAL_BINDER_AVAILABLE
                && initialDecision != AutostartExecutionGate.Decision.OPERATION_IN_PROGRESS);

        FakeWatchdogPreferences watchdogPrefs = new FakeWatchdogPreferences();
        watchdogPrefs.enabled = true;
        FakeAutostartPreferences autostartPrefs = new FakeAutostartPreferences();
        DiagnosticLog log = new DiagnosticLog();

        try {
            WatchdogWorker worker = buildWorker(
                    signal -> StartResult.started(),
                    gate,
                    autostartPrefs,
                    watchdogPrefs,
                    log);
            assertEquals(ListenableWorker.Result.retry(), worker.doWork());
            assertTrue(log.formatAll().contains("already running"));
        } finally {
            gate.finishOperation();
        }
    }

    @Test
    public void mapsStartResultsAndReleasesExecutionGate() {
        FakeWatchdogPreferences watchdogPrefs = new FakeWatchdogPreferences();
        watchdogPrefs.enabled = true;
        FakeAutostartPreferences autostartPrefs = new FakeAutostartPreferences();
        AutostartExecutionGate gate = new AutostartExecutionGate();
        DiagnosticLog log = new DiagnosticLog();

        WatchdogWorker started = buildWorker(
                signal -> StartResult.started(), gate, autostartPrefs, watchdogPrefs, log);
        assertEquals(ListenableWorker.Result.success(), started.doWork());
        assertTrue(log.formatAll().contains("restarted Shizuku successfully"));

        // Gate must have been released by the previous run.
        WatchdogWorker retryable = buildWorker(
                signal -> StartResult.retryableFailure(
                        new OperationError("TEMP", "Temporary error")),
                gate,
                autostartPrefs,
                watchdogPrefs,
                log);
        assertEquals(ListenableWorker.Result.retry(), retryable.doWork());

        WatchdogWorker permanent = buildWorker(
                signal -> StartResult.permanentFailure(
                        new OperationError("PERM", "Permanent error")),
                gate,
                autostartPrefs,
                watchdogPrefs,
                log);
        assertEquals(ListenableWorker.Result.failure(), permanent.doWork());
    }
}
