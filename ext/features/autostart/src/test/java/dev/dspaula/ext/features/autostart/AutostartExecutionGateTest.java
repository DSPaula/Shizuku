package dev.dspaula.ext.features.autostart;

import org.junit.Test;

import static org.junit.Assert.*;

public class AutostartExecutionGateTest {

    @Test
    public void externalBinderPreventsPendingOperation() {
        AutostartExecutionGate gate = new AutostartExecutionGate();

        assertTrue(gate.markExternalBinderAvailable());
        assertEquals(
                AutostartExecutionGate.Decision.EXTERNAL_BINDER_AVAILABLE,
                gate.tryBeginOperation());
        assertFalse(gate.isOperationRunning());
    }

    @Test
    public void externalBinderDoesNotInterruptRunningOperation() {
        AutostartExecutionGate gate = new AutostartExecutionGate();

        assertEquals(
                AutostartExecutionGate.Decision.START,
                gate.tryBeginOperation());

        assertFalse(gate.markExternalBinderAvailable());
        assertTrue(gate.isOperationRunning());
        assertFalse(gate.isExternalBinderAvailable());

        gate.finishOperation();

        assertEquals(
                AutostartExecutionGate.Decision.START,
                gate.tryBeginOperation());
        gate.finishOperation();
    }

    @Test
    public void onlyOneOperationCanRunAtATime() {
        AutostartExecutionGate gate = new AutostartExecutionGate();

        assertEquals(
                AutostartExecutionGate.Decision.START,
                gate.tryBeginOperation());
        assertEquals(
                AutostartExecutionGate.Decision.OPERATION_IN_PROGRESS,
                gate.tryBeginOperation());

        gate.finishOperation();

        assertEquals(
                AutostartExecutionGate.Decision.START,
                gate.tryBeginOperation());
        gate.finishOperation();
    }

    @Test
    public void explicitStartCanClearExternalBinderState() {
        AutostartExecutionGate gate = new AutostartExecutionGate();

        assertTrue(gate.markExternalBinderAvailable());
        gate.clearExternalBinderAvailable();

        assertEquals(
                AutostartExecutionGate.Decision.START,
                gate.tryBeginOperation());
        gate.finishOperation();
    }
}
