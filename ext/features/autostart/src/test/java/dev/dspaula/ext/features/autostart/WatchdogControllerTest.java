package dev.dspaula.ext.features.autostart;

import org.junit.Test;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WatchdogControllerTest {

    private static final class FakeWatchdogPreferences implements WatchdogPreferences {
        private boolean enabled;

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
        private boolean autostartEnabled;
        private long manualStopAtMillis;

        @Override
        public boolean isAutostartEnabled() {
            return autostartEnabled;
        }

        @Override
        public void setAutostartEnabled(boolean enabled) {
            this.autostartEnabled = enabled;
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

    private static final class FakeWatchdogScheduler implements WatchdogScheduler {
        int periodicCalls;
        int recoveryCalls;
        int cancelCalls;

        @Override
        public void schedulePeriodic() {
            periodicCalls++;
        }

        @Override
        public void scheduleRecovery() {
            recoveryCalls++;
        }

        @Override
        public void cancelAll() {
            cancelCalls++;
        }
    }

    @Test
    public void reconcileSchedulesPeriodicWhenEnabledAndCancelsWhenDisabled() {
        FakeWatchdogPreferences watchdogPrefs = new FakeWatchdogPreferences();
        FakeAutostartPreferences autostartPrefs = new FakeAutostartPreferences();
        FakeWatchdogScheduler scheduler = new FakeWatchdogScheduler();
        WatchdogController controller = new WatchdogController(
                watchdogPrefs, autostartPrefs, scheduler, new DiagnosticLog());

        controller.reconcile(false);
        assertEquals(1, scheduler.cancelCalls);
        assertEquals(0, scheduler.periodicCalls);

        watchdogPrefs.setWatchdogEnabled(true);
        controller.reconcile(true);
        assertEquals(1, scheduler.periodicCalls);
        assertEquals(0, scheduler.recoveryCalls);
    }

    @Test
    public void enablingWatchdogClearsManualStopAndSchedulesRecoveryOnlyIfBinderDead() {
        FakeWatchdogPreferences watchdogPrefs = new FakeWatchdogPreferences();
        FakeAutostartPreferences autostartPrefs = new FakeAutostartPreferences();
        autostartPrefs.recordManualStop(123456L);
        FakeWatchdogScheduler scheduler = new FakeWatchdogScheduler();
        WatchdogController controller = new WatchdogController(
                watchdogPrefs, autostartPrefs, scheduler, new DiagnosticLog());

        controller.setWatchdogEnabled(true, false);
        assertTrue(controller.isWatchdogEnabled());
        assertEquals(0L, autostartPrefs.getManualStopAtMillis());
        assertEquals(1, scheduler.periodicCalls);
        assertEquals(1, scheduler.recoveryCalls);

        controller.setWatchdogEnabled(false, false);
        assertFalse(controller.isWatchdogEnabled());
        assertEquals(1, scheduler.cancelCalls);

        controller.setWatchdogEnabled(true, true);
        assertEquals(2, scheduler.periodicCalls);
        assertEquals(1, scheduler.recoveryCalls);
    }

    @Test
    public void unexpectedDisconnectSchedulesRecoveryOnlyWhenEnabledAndNotManualStop() {
        FakeWatchdogPreferences watchdogPrefs = new FakeWatchdogPreferences();
        watchdogPrefs.setWatchdogEnabled(true);
        FakeAutostartPreferences autostartPrefs = new FakeAutostartPreferences();
        FakeWatchdogScheduler scheduler = new FakeWatchdogScheduler();
        DiagnosticLog log = new DiagnosticLog();
        WatchdogController controller = new WatchdogController(
                watchdogPrefs, autostartPrefs, scheduler, log);

        // Disconnection without prior alive state does not trigger recovery.
        controller.onBinderStateChanged(false);
        assertEquals(0, scheduler.recoveryCalls);

        // Unexpected stop from alive state triggers recovery.
        controller.onBinderStateChanged(true);
        controller.onBinderStateChanged(false);
        assertEquals(1, scheduler.recoveryCalls);

        // Manual stop suppresses recovery.
        controller.onBinderStateChanged(true);
        autostartPrefs.recordManualStop(999_999L);
        controller.onBinderStateChanged(false);
        assertEquals(1, scheduler.recoveryCalls);
        assertTrue(log.formatAll().contains("stopped manually"));
    }
}
