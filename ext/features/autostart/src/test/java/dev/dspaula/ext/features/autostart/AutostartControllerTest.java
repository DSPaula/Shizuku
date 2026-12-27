package dev.dspaula.ext.features.autostart;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class AutostartControllerTest {

    private FakePreferences preferences;
    private FakeScheduler scheduler;
    private FakeComponentController componentController;
    private AutostartController controller;

    @Before
    public void setUp() {
        preferences = new FakePreferences();
        scheduler = new FakeScheduler();
        componentController = new FakeComponentController();
        controller = new AutostartController(
                preferences, scheduler, new AutostartExecutionGate(),
                componentController);
    }

    @Test
    public void bootBeforeUserUnlockDoesNotSchedule() {
        preferences.enabled = true;

        controller.onBootCompleted(false);

        assertEquals(0, scheduler.uniqueEnqueues);
    }

    @Test
    public void unlockedBootSchedulesWhenEnabledWithoutManualStop() {
        preferences.enabled = true;

        controller.onBootCompleted(true);

        assertEquals(1, scheduler.uniqueEnqueues);
    }

    @Test
    public void manualStopSuppressesBootScheduling() {
        preferences.enabled = true;
        preferences.manualStopAt = 123456L;

        controller.onBootCompleted(true);

        assertEquals(0, scheduler.uniqueEnqueues);
    }

    @Test
    public void disabledAutostartDoesNotScheduleAfterBoot() {
        preferences.enabled = false;

        controller.onBootCompleted(true);

        assertEquals(0, scheduler.uniqueEnqueues);
    }

    @Test
    public void disablingAutostartCancelsPendingWork() {
        controller.setAutostartEnabled(false, true);

        assertFalse(preferences.enabled);
        assertEquals(1, scheduler.cancellations);
        assertEquals(0, scheduler.uniqueEnqueues);
    }

    @Test
    public void enablingAutostartAfterUnlockSchedulesWork() {
        preferences.manualStopAt = 123456L;

        controller.setAutostartEnabled(true, true);

        assertTrue(preferences.enabled);
        assertEquals(0L, preferences.manualStopAt);
        assertEquals(1, scheduler.uniqueEnqueues);
    }

    @Test
    public void explicitStartClearsManualStopAndReplacesWork() {
        preferences.manualStopAt = 123456L;

        controller.onExplicitStart();

        assertEquals(0L, preferences.manualStopAt);
        assertEquals(1, scheduler.explicitEnqueues);
    }

    @Test
    public void manualStopPersistsTimestampAndCancelsWork() {
        controller.onManualStop(987654L);

        assertEquals(987654L, preferences.manualStopAt);
        assertEquals(1, scheduler.cancellations);
    }

    @Test
    public void externalBinderClearsManualStopAndCancelsPendingWorkWhenNoOperationIsRunning() {
        AutostartExecutionGate gate = new AutostartExecutionGate();
        AutostartController sharedController =
                new AutostartController(preferences, scheduler, gate);
        preferences.manualStopAt = 123456L;

        sharedController.onBinderAvailableExternally();

        assertEquals(0L, preferences.manualStopAt);
        assertEquals(1, scheduler.cancellations);
        assertTrue(gate.isExternalBinderAvailable());
    }

    @Test
    public void externalBinderClearsManualStopWithoutCancelingOwnRunningOperation() {
        AutostartExecutionGate gate = new AutostartExecutionGate();
        AutostartController sharedController =
                new AutostartController(preferences, scheduler, gate);
        preferences.manualStopAt = 123456L;

        assertEquals(
                AutostartExecutionGate.Decision.START,
                gate.tryBeginOperation());

        sharedController.onBinderAvailableExternally();

        assertEquals(0L, preferences.manualStopAt);
        assertEquals(0, scheduler.cancellations);
        assertTrue(gate.isOperationRunning());

        gate.finishOperation();
    }

    @Test
    public void failedManualStopClearsOnlySuppression() {
        AutostartExecutionGate gate = new AutostartExecutionGate();
        AutostartController sharedController = new AutostartController(
                preferences, scheduler, gate, componentController);
        preferences.manualStopAt = 123456L;
        assertTrue(gate.markExternalBinderAvailable());

        sharedController.onManualStop(987654L);
        sharedController.onManualStopRequestFailed();

        assertEquals(0L, preferences.manualStopAt);
        assertTrue(gate.isExternalBinderAvailable());
        assertEquals(1, scheduler.cancellations);
        assertEquals(0, scheduler.uniqueEnqueues);
        assertEquals(0, scheduler.explicitEnqueues);
    }

    @Test
    public void manualStopRejectsNonPositiveTimestamp() {
        assertThrows(
                IllegalArgumentException.class,
                () -> controller.onManualStop(0L));

        assertEquals(0L, preferences.manualStopAt);
        assertEquals(0, scheduler.cancellations);
    }

    @Test
    public void reconcileComponentStateRestoresPersistedPreference() {
        preferences.enabled = true;
        controller.reconcileComponentState();
        assertTrue(componentController.lastEnabled);
        assertEquals(1, componentController.calls);
    }

    @Test
    public void reconcileComponentStateDisablesReceiverWhenPreferenceIsOff() {
        preferences.enabled = false;
        controller.reconcileComponentState();
        assertFalse(componentController.lastEnabled);
        assertEquals(1, componentController.calls);
    }

    @Test
    public void enablingBeforeUserUnlockDoesNotScheduleWork() {
        preferences.manualStopAt = 123456L;
        controller.setAutostartEnabled(true, false);
        assertTrue(preferences.enabled);
        assertEquals(0L, preferences.manualStopAt);
        assertTrue(componentController.lastEnabled);
        assertEquals(0, scheduler.uniqueEnqueues);
    }

    @Test
    public void manualStartClearsSuppressionAndExternalBinderState() {
        AutostartExecutionGate gate = new AutostartExecutionGate();
        AutostartController sharedController = new AutostartController(
                preferences, scheduler, gate, componentController);
        preferences.manualStopAt = 123456L;
        assertTrue(gate.markExternalBinderAvailable());

        sharedController.onManualStartRequested();

        assertEquals(0L, preferences.manualStopAt);
        assertFalse(gate.isExternalBinderAvailable());
        assertEquals(1, scheduler.cancellations);
        assertEquals(0, scheduler.uniqueEnqueues);
        assertEquals(0, scheduler.explicitEnqueues);
    }

    @Test
    public void enabledStateReflectsPersistedPreference() {
        preferences.enabled = true;
        assertTrue(controller.isAutostartEnabled());
        preferences.enabled = false;
        assertFalse(controller.isAutostartEnabled());
    }

    @Test
    public void enablingAutostartUpdatesReceiverEvenWhenUserIsLocked() {
        controller.setAutostartEnabled(true, false);
        assertTrue(componentController.lastEnabled);
        assertEquals(1, componentController.calls);
    }

    private static final class FakeComponentController
            implements AutostartComponentController {
        boolean lastEnabled;
        int calls;

        @Override
        public void setEnabled(boolean enabled) {
            lastEnabled = enabled;
            calls++;
        }
    }

    private static final class FakePreferences
            implements AutostartPreferences {

        boolean enabled;
        long manualStopAt;

        @Override
        public boolean isAutostartEnabled() {
            return enabled;
        }

        @Override
        public void setAutostartEnabled(boolean enabled) {
            this.enabled = enabled;
            if (enabled) {
                manualStopAt = 0L;
            }
        }

        @Override
        public long getManualStopAtMillis() {
            return manualStopAt;
        }

        @Override
        public void recordManualStop(long timestampMillis) {
            if (timestampMillis <= 0L) {
                throw new IllegalArgumentException();
            }
            manualStopAt = timestampMillis;
        }

        @Override
        public void clearManualStop() {
            manualStopAt = 0L;
        }
    }

    private static final class FakeScheduler
            implements AutostartScheduler {

        int uniqueEnqueues;
        int explicitEnqueues;
        int cancellations;

        @Override
        public void enqueueUniqueStart() {
            uniqueEnqueues++;
        }

        @Override
        public void enqueueExplicitStart() {
            explicitEnqueues++;
        }

        @Override
        public void cancelPendingStart() {
            cancellations++;
        }
    }
}
