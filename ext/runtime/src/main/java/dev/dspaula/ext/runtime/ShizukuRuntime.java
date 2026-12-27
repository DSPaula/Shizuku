package dev.dspaula.ext.runtime;

import androidx.annotation.NonNull;

import java.util.Objects;

import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.start.CancellableShizukuStartOperation;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

/** Owns the lifecycle of the composed Shizuku runtime. */
public final class ShizukuRuntime implements AutoCloseable {

    private final ShizukuClient shizukuClient;
    private final ShizukuStartOperation startOperation;

    private boolean closed;

    ShizukuRuntime(
            @NonNull ShizukuClient shizukuClient,
            @NonNull ShizukuStartOperation startOperation) {
        this.shizukuClient = Objects.requireNonNull(shizukuClient);
        this.startOperation = Objects.requireNonNull(startOperation);
    }

    @NonNull
    public ShizukuClient getShizukuClient() {
        ensureOpen();
        return shizukuClient;
    }

    @NonNull
    public ShizukuStartOperation getStartOperation() {
        ensureOpen();
        return startOperation;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }

        // Cancel the operation before closing its Shizuku client.
        if (startOperation instanceof CancellableShizukuStartOperation) {
            ((CancellableShizukuStartOperation) startOperation).cancel();
        }

        shizukuClient.close();
        closed = true;
    }

    private synchronized void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("ShizukuRuntime is closed");
        }
    }
}
