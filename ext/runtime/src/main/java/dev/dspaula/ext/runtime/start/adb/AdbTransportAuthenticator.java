package dev.dspaula.ext.runtime.start.adb;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import dev.dspaula.ext.features.network.NetworkTransportSelector;

/**
 * Authenticates an ADB transport candidate.
 *
 * <p>Implementations must complete the actual ADB authentication handshake.
 * Endpoint reachability alone must never produce an authenticated connection.</p>
 */
public interface AdbTransportAuthenticator {

    @NonNull
    AuthenticatedAdbConnection authenticate(
            @NonNull NetworkTransportSelector.Candidate candidate,
            @NonNull CancellationSignal cancellationSignal)
            throws AdbOperationException;
}
