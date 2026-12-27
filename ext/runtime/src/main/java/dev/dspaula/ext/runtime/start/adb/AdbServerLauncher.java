package dev.dspaula.ext.runtime.start.adb;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

/**
 * Launches the Shizuku server through an authenticated ADB connection.
 */
public interface AdbServerLauncher {

    void launch(
            @NonNull AuthenticatedAdbConnection connection,
            @NonNull CancellationSignal cancellationSignal)
            throws AdbOperationException;
}
