package dev.dspaula.ext.core.result;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class OperationErrorTest {

    @Test
    public void shouldPreserveCodeAndMessage() {
        OperationError error = new OperationError(
                "SHIZUKU_UNAVAILABLE",
                "Shizuku is not available"
        );

        assertEquals("SHIZUKU_UNAVAILABLE", error.getCode());
        assertEquals("Shizuku is not available", error.getMessage());
        assertNull(error.getCause());
    }

    @Test
    public void shouldPreserveCause() {
        RuntimeException cause = new RuntimeException("Binder failure");

        OperationError error = new OperationError(
                "BINDER_ERROR",
                "Binder operation failed",
                cause
        );

        assertEquals("BINDER_ERROR", error.getCode());
        assertEquals("Binder operation failed", error.getMessage());
        assertSame(cause, error.getCause());
    }

    @Test
    public void shouldTrimCodeAndMessage() {
        OperationError error = new OperationError(
                "  NETWORK_ERROR  ",
                "  Connection failed  "
        );

        assertEquals("NETWORK_ERROR", error.getCode());
        assertEquals("Connection failed", error.getMessage());
    }

    @Test(expected = NullPointerException.class)
    public void shouldRejectNullCode() {
        new OperationError(null, "Error");
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldRejectBlankCode() {
        new OperationError("   ", "Error");
    }

    @Test(expected = NullPointerException.class)
    public void shouldRejectNullMessage() {
        new OperationError("ERROR", null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldRejectBlankMessage() {
        new OperationError("ERROR", "   ");
    }
}
