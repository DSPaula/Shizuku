package dev.dspaula.ext.core.result;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class OperationResultTest {

    @Test
    public void shouldRepresentSuccessfulOperation() {
        OperationResult result = OperationResult.success();

        assertTrue(result.isSuccessful());
        assertFalse(result.isFailure());
        assertNull(result.getError());
    }

    @Test
    public void shouldRepresentFailedOperation() {
        OperationError error = new OperationError(
                "BINDER_ERROR",
                "Binder operation failed"
        );

        OperationResult result = OperationResult.failure(error);

        assertFalse(result.isSuccessful());
        assertTrue(result.isFailure());
        assertSame(error, result.getError());
    }

    @Test(expected = NullPointerException.class)
    public void shouldRejectFailureWithoutError() {
        OperationResult.failure(null);
    }
}
