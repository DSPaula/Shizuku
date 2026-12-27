package dev.dspaula.ext.features.autostart;

import androidx.work.ListenableWorker;

import org.junit.Test;

import dev.dspaula.ext.core.result.OperationError;
import dev.dspaula.ext.core.start.StartResult;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class AutostartWorkerTest {

    @Test
    public void startedAndAlreadyRunningReturnSuccess() {
        assertEquals(
                "Success",
                AutostartWorker.mapResult(StartResult.started(), 0)
                        .getClass().getSimpleName());

        assertEquals(
                "Success",
                AutostartWorker.mapResult(StartResult.alreadyRunning(), 0)
                        .getClass().getSimpleName());
    }

    @Test
    public void retryableFailureRetriesOnlyFiveTimes() {
        OperationError error = new OperationError(
                "ADB_UNAVAILABLE",
                "ADB endpoint is unavailable");

        StartResult retryable = StartResult.retryableFailure(error);

        for (int attempt = 0; attempt < AutostartPolicy.MAX_RETRIES; attempt++) {
            ListenableWorker.Result result =
                    AutostartWorker.mapResult(retryable, attempt);

            assertEquals(
                    "Retry at attempt " + attempt,
                    "Retry",
                    result.getClass().getSimpleName());
        }

        ListenableWorker.Result exhausted =
                AutostartWorker.mapResult(
                        retryable,
                        AutostartPolicy.MAX_RETRIES);

        assertEquals("Failure", exhausted.getClass().getSimpleName());
        assertEquals(
                "ADB_UNAVAILABLE",
                exhausted.getOutputData().getString(
                        AutostartWorker.OUTPUT_ERROR_CODE));
        assertEquals(
                "ADB endpoint is unavailable",
                exhausted.getOutputData().getString(
                        AutostartWorker.OUTPUT_ERROR_MESSAGE));
    }

    @Test
    public void permanentFailurePreservesErrorDetails() {
        StartResult permanent = StartResult.permanentFailure(
                new OperationError("INVALID_CONFIGURATION", "Invalid ADB configuration"));

        ListenableWorker.Result result =
                AutostartWorker.mapResult(permanent, 0);

        assertEquals("Failure", result.getClass().getSimpleName());
        assertEquals(
                "INVALID_CONFIGURATION",
                result.getOutputData().getString(
                        AutostartWorker.OUTPUT_ERROR_CODE));
        assertEquals(
                "Invalid ADB configuration",
                result.getOutputData().getString(
                        AutostartWorker.OUTPUT_ERROR_MESSAGE));
    }

    @Test
    public void cancelledMustNotBecomeAnOrdinaryWorkerResult() {
        assertThrows(
                IllegalArgumentException.class,
                () -> AutostartWorker.mapResult(
                        StartResult.cancelled(),
                        0));
    }
}
