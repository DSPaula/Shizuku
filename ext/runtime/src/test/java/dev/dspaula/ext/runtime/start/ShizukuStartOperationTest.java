package dev.dspaula.ext.runtime.start;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import org.junit.Test;

import dev.dspaula.ext.core.start.StartResult;

import static org.junit.Assert.assertSame;

public class ShizukuStartOperationTest {

    @Test
    public void implementationReceivesCancellationSignalAndReturnsItsResult() {
        CancellationSignal cancellationSignal = new CancellationSignal();
        StartResult expected = StartResult.started();

        ShizukuStartOperation operation = new ShizukuStartOperation() {
            @Override
            public StartResult execute(
                    @NonNull CancellationSignal receivedSignal) {
                assertSame(cancellationSignal, receivedSignal);
                return expected;
            }
        };

        assertSame(expected, operation.execute(cancellationSignal));
    }
}
