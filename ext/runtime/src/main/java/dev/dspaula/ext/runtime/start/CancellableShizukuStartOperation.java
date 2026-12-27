package dev.dspaula.ext.runtime.start;

/** A start operation that can be cancelled by its owning runtime. */
public interface CancellableShizukuStartOperation extends ShizukuStartOperation {
    void cancel();
}
