package dev.dspaula.ext.core.start;

import org.junit.Test;

import dev.dspaula.ext.core.result.OperationError;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class StartResultTest {

    @Test
    public void startedHasNoError() {
        StartResult result = StartResult.started();

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertNull(result.getError());
    }

    @Test
    public void alreadyRunningHasNoError() {
        StartResult result = StartResult.alreadyRunning();

        assertEquals(StartResult.Status.ALREADY_RUNNING, result.getStatus());
        assertNull(result.getError());
    }

    @Test
    public void retryableFailurePreservesError() {
        OperationError error = new OperationError("ADB_TIMEOUT", "ADB timed out");

        StartResult result = StartResult.retryableFailure(error);

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertSame(error, result.getError());
    }

    @Test
    public void permanentFailurePreservesError() {
        OperationError error = new OperationError("INVALID_CONFIG", "Invalid configuration");

        StartResult result = StartResult.permanentFailure(error);

        assertEquals(StartResult.Status.PERMANENT_FAILURE, result.getStatus());
        assertSame(error, result.getError());
    }

    @Test
    public void cancelledIsNotAnOperationalFailure() {
        StartResult result = StartResult.cancelled();

        assertEquals(StartResult.Status.CANCELLED, result.getStatus());
        assertNull(result.getError());
    }

    @Test(expected = NullPointerException.class)
    public void retryableFailureRequiresError() {
        StartResult.retryableFailure(null);
    }

    @Test(expected = NullPointerException.class)
    public void permanentFailureRequiresError() {
        StartResult.permanentFailure(null);
    }
}
