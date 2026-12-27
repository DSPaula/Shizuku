package dev.dspaula.ext.features.autostart;

import androidx.annotation.NonNull;

import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

/**
 * Supplies the application-owned Shizuku start operation.
 *
 * The provider must return the operation belonging to the shared runtime.
 * It must not create or close a runtime for an individual Worker.
 */
public interface AutostartOperationProvider {

    @NonNull
    ShizukuStartOperation getStartOperation();
}
