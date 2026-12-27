package dev.dspaula.ext.runtime.start;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import dev.dspaula.ext.core.start.StartResult;

/**
 * Shared contract for executing a complete Shizuku server start operation.
 *
 * <p>The operation checks the current Binder state, evaluates compatibility
 * and transport requirements, establishes an authenticated ADB connection,
 * performs Wireless pairing when necessary, launches the server and confirms
 * that its Binder becomes available.</p>
 *
 * <p>This is the common execution primitive for features that need to request
 * a server start, including Autostart, Watchdog recovery and Automation.
 * Those features retain ownership of their own triggers, policies,
 * scheduling, limits and user preferences. They must invoke this operation
 * rather than implement competing server-launch sequences.</p>
 *
 * <p>Network configuration and transport policy are consumed by the start
 * implementation but are not owned or changed by this operation. When TCP
 * mode is enabled, the last successfully authenticated TCP port may be tried
 * after checking that its listener is still available and authenticating the
 * connection again. A remembered port must never enable TCP or create a
 * listener. If TCP is disabled, unavailable or authentication fails, the
 * implementation proceeds to Wireless discovery.</p>
 *
 * <p>Wireless connections reuse the persisted shared RSA identity. Pairing
 * is performed only when that identity is absent, unusable or rejected.
 * The runtime obtains the pairing code through PairingCodeProvider; the
 * application may provide automatic AccessibilityService capture or manual
 * entry as a fallback. Runtime must not depend directly on the service or UI,
 * open the system pairing screen, or grant accessibility permission.</p>
 *
 * <p>The operation does not own Autostart, Network, Watchdog or Automation
 * policies, and does not perform update checks, downloads or installation.
 * Compatibility checks required to execute a start belong to this operation;
 * device-specific feature policy remains with the Compatibility feature.</p>
 *
 * <p>Implementations must use bounded timeouts and observe cancellation
 * throughout the sequence. A temporarily unavailable pairing-code provider
 * or pairing-code timeout must produce RETRYABLE_FAILURE with an appropriate
 * OperationError, such as PAIRING_CODE_UNAVAILABLE. Explicit cancellation
 * must return CANCELLED. A pending pairing interaction is not by itself a
 * permanent failure.</p>
 *
 * <p>When using the shared ShizukuClient, implementations must register
 * their state listener, re-check the current state after registration to
 * avoid missing a Binder event, and remove the listener when the operation
 * ends. They must not close the shared client.</p>
 *
 * <p>The operation executes synchronously on the calling worker thread.
 * It must not perform unbounded waits or return a null result.</p>
 */
public interface ShizukuStartOperation {

    /**
     * Executes the complete start operation.
     *
     * @param cancellationSignal non-null signal used to request cancellation
     * @return non-null outcome of the operation
     */
    @NonNull
    StartResult execute(@NonNull CancellationSignal cancellationSignal);
}
