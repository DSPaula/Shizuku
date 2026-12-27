package dev.dspaula.ext.runtime.start;

import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.SystemClock;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import dev.dspaula.ext.core.result.OperationError;
import dev.dspaula.ext.core.start.StartResult;
import dev.dspaula.ext.features.network.AdbMdnsDiscovery;
import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.start.adb.AdbOperationException;
import dev.dspaula.ext.runtime.start.adb.AdbServerLauncher;
import dev.dspaula.ext.runtime.start.adb.AdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.AuthenticatedAdbConnection;
import dev.dspaula.ext.runtime.start.adb.PairingCodeProvider;

/** Coordinates TCP, Wireless TLS pairing, server launch and Binder confirmation. */
public final class NetworkShizukuStartOperation
        implements CancellableShizukuStartOperation {

    private static final int TCP_PROBE_TIMEOUT_MILLIS = 2_000;
    private static final long BINDER_TIMEOUT_MILLIS = 15_000;
    private static final long BINDER_POLL_INTERVAL_MILLIS = 50;

    private final ShizukuClient shizukuClient;
    private final NetworkTransportSelector transportSelector;
    private final AdbTransportAuthenticator authenticator;
    private final AdbServerLauncher serverLauncher;
    private final String tcpHost;
    private final WirelessDebuggingPreparer wirelessDebuggingPreparer;
    private final PairingCodeProvider pairingCodeProvider;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<CancellationSignal> activeSignal =
            new AtomicReference<>();
    private final AtomicReference<AuthenticatedAdbConnection> activeConnection =
            new AtomicReference<>();

    public NetworkShizukuStartOperation(
            @NonNull ShizukuClient shizukuClient,
            @NonNull NetworkTransportSelector transportSelector,
            @NonNull AdbTransportAuthenticator authenticator,
            @NonNull AdbServerLauncher serverLauncher,
            @NonNull String tcpHost) {
        this(shizukuClient, transportSelector, authenticator, serverLauncher,
                tcpHost, cancellationSignal -> { }, null);
    }

    public NetworkShizukuStartOperation(
            @NonNull ShizukuClient shizukuClient,
            @NonNull NetworkTransportSelector transportSelector,
            @NonNull AdbTransportAuthenticator authenticator,
            @NonNull AdbServerLauncher serverLauncher,
            @NonNull String tcpHost,
            @NonNull WirelessDebuggingPreparer wirelessDebuggingPreparer) {
        this(shizukuClient, transportSelector, authenticator, serverLauncher,
                tcpHost, wirelessDebuggingPreparer, null);
    }

    public NetworkShizukuStartOperation(
            @NonNull ShizukuClient shizukuClient,
            @NonNull NetworkTransportSelector transportSelector,
            @NonNull AdbTransportAuthenticator authenticator,
            @NonNull AdbServerLauncher serverLauncher,
            @NonNull String tcpHost,
            @NonNull WirelessDebuggingPreparer wirelessDebuggingPreparer,
            PairingCodeProvider pairingCodeProvider) {
        this.shizukuClient = Objects.requireNonNull(shizukuClient);
        this.transportSelector = Objects.requireNonNull(transportSelector);
        this.authenticator = Objects.requireNonNull(authenticator);
        this.serverLauncher = Objects.requireNonNull(serverLauncher);
        this.wirelessDebuggingPreparer =
                Objects.requireNonNull(wirelessDebuggingPreparer);
        this.pairingCodeProvider = pairingCodeProvider;

        if (tcpHost == null || tcpHost.trim().isEmpty()) {
            throw new IllegalArgumentException("tcpHost must not be empty");
        }
        this.tcpHost = tcpHost.trim();
    }

    @Override
    public void cancel() {
        CancellationSignal signal = activeSignal.get();
        if (signal != null) {
            try {
                signal.cancel();
            } catch (RuntimeException ignored) {
                // Continue to close the active socket even if cancellation races.
            }
        }

        AuthenticatedAdbConnection connection = activeConnection.getAndSet(null);
        closeQuietly(connection);
    }

    @NonNull
    @Override
    public StartResult execute(@NonNull CancellationSignal cancellationSignal) {
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");

        if (!running.compareAndSet(false, true)) {
            return retryable(
                    "START_ALREADY_IN_PROGRESS",
                    "A Shizuku start operation is already running.");
        }

        activeSignal.set(cancellationSignal);
        try {
            return executeInternal(cancellationSignal);
        } finally {
            activeSignal.compareAndSet(cancellationSignal, null);
            AuthenticatedAdbConnection connection = activeConnection.getAndSet(null);
            closeQuietly(connection);
            running.set(false);
        }
    }

    private StartResult executeInternal(CancellationSignal signal) {
        try {
            signal.throwIfCanceled();
            shizukuClient.start();

            if (shizukuClient.isBinderAlive()) {
                return StartResult.alreadyRunning();
            }

            // Classic TCP is always attempted first and can never trigger pairing.
            List<NetworkTransportSelector.Candidate> tcpCandidates =
                    transportSelector.resolveTcpCandidates(
                            tcpHost, TCP_PROBE_TIMEOUT_MILLIS, signal);

            // One pairing attempt is allowed for the entire start operation.
            boolean[] pairingAttempted = {false};

            AttemptOutcome tcpOutcome =
                    attemptCandidates(tcpCandidates, signal, false, pairingAttempted);
            if (tcpOutcome.result != null) {
                return tcpOutcome.result;
            }

            signal.throwIfCanceled();

            AdbOperationException preparationError = null;
            if (transportSelector.isWirelessDiscoveryAvailable()) {
                try {
                    wirelessDebuggingPreparer.prepare(signal);
                } catch (AdbOperationException exception) {
                    if (signal.isCanceled()) return StartResult.cancelled();
                    preparationError = exception;
                }
            }

            List<NetworkTransportSelector.Candidate> wirelessCandidates =
                    transportSelector.resolveWirelessCandidates(signal);

            if (wirelessCandidates.isEmpty()) {
                if (preparationError != null) return failure(preparationError);
                if (tcpOutcome.authenticationError != null) {
                    return failure(tcpOutcome.authenticationError);
                }
                return retryable(
                        "NO_ADB_ENDPOINT",
                        "No eligible ADB transport endpoint was discovered.");
            }

            AttemptOutcome wirelessOutcome =
                    attemptCandidates(wirelessCandidates, signal, true, pairingAttempted);
            if (wirelessOutcome.result != null) return wirelessOutcome.result;

            if (wirelessOutcome.authenticationError != null) {
                return failure(wirelessOutcome.authenticationError);
            }
            if (preparationError != null) return failure(preparationError);
            if (tcpOutcome.authenticationError != null) {
                return failure(tcpOutcome.authenticationError);
            }

            return retryable(
                    "ADB_AUTHENTICATION_FAILED",
                    "No ADB transport could be authenticated.");

        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return StartResult.cancelled();
        } catch (OperationCanceledException exception) {
            return StartResult.cancelled();
        } catch (RuntimeException exception) {
            if (signal.isCanceled()) return StartResult.cancelled();
            return StartResult.retryableFailure(new OperationError(
                    "START_OPERATION_ERROR",
                    "The Shizuku start operation failed unexpectedly.",
                    exception));
        }
    }

    private AttemptOutcome attemptCandidates(
            List<NetworkTransportSelector.Candidate> candidates,
            CancellationSignal signal,
            boolean allowPairing,
            boolean[] pairingAttempted) throws InterruptedException {

        AdbOperationException lastAuthenticationError = null;

        for (NetworkTransportSelector.Candidate candidate : candidates) {
            signal.throwIfCanceled();

            AuthenticatedAdbConnection connection;
            try {
                connection = authenticate(
                        candidate, signal, allowPairing, pairingAttempted);
            } catch (AdbOperationException exception) {
                if (signal.isCanceled()) {
                    return new AttemptOutcome(StartResult.cancelled(), null);
                }
                lastAuthenticationError = exception;
                continue;
            }

            activeConnection.set(connection);
            try {
                signal.throwIfCanceled();
                transportSelector.onAuthenticationSucceeded(candidate);
                serverLauncher.launch(connection, signal);
                signal.throwIfCanceled();

                if (awaitBinder(signal)) {
                    return new AttemptOutcome(StartResult.started(), null);
                }
                return new AttemptOutcome(retryable(
                        "BINDER_CONFIRMATION_TIMEOUT",
                        "The server launch completed but its Binder was not confirmed."), null);

            } catch (AdbOperationException exception) {
                if (signal.isCanceled()) {
                    return new AttemptOutcome(StartResult.cancelled(), null);
                }
                return new AttemptOutcome(failure(exception), null);
            } finally {
                activeConnection.compareAndSet(connection, null);
                closeQuietly(connection);
            }
        }

        return new AttemptOutcome(null, lastAuthenticationError);
    }

    private AuthenticatedAdbConnection authenticate(
            NetworkTransportSelector.Candidate candidate,
            CancellationSignal signal,
            boolean allowPairing,
            boolean[] pairingAttempted) throws AdbOperationException {

        try {
            return Objects.requireNonNull(
                    authenticator.authenticate(candidate, signal),
                    "Authenticator returned a null connection");
        } catch (AdbOperationException firstFailure) {
            if (signal.isCanceled()) throw new OperationCanceledException();

            if (!allowPairing
                    || pairingCodeProvider == null
                    || !"ADB_PAIRING_REQUIRED".equals(firstFailure.getCode())) {
                throw firstFailure;
            }

            if (pairingAttempted[0]) {
                throw new AdbOperationException(
                        "ADB_PAIRING_ALREADY_ATTEMPTED",
                        "Wireless ADB pairing was already attempted during this start operation.",
                        true,
                        firstFailure);
            }

            // Mark before mDNS resolution/provider invocation: ambiguity, failure,
            // or cancellation must not cause another pairing attempt on another host.
            pairingAttempted[0] = true;

            AdbMdnsDiscovery.Endpoint pairingEndpoint =
                    selectPairingEndpoint(candidate, signal);

            if (pairingEndpoint == null) {
                throw new AdbOperationException(
                        "ADB_PAIRING_ENDPOINT_AMBIGUOUS",
                        "Could not select one unambiguous Wireless ADB pairing endpoint.",
                        true,
                        firstFailure);
            }

            final boolean paired;
            try {
                paired = pairingCodeProvider.pair(
                        pairingEndpoint.getHost(),
                        pairingEndpoint.getPort(),
                        signal);
            } catch (RuntimeException pairingFailure) {
                if (signal.isCanceled()) throw new OperationCanceledException();
                throw new AdbOperationException(
                        "ADB_PAIRING_FAILED",
                        "Wireless ADB pairing could not be completed.",
                        true,
                        pairingFailure);
            }

            if (signal.isCanceled()) throw new OperationCanceledException();
            if (!paired) {
                throw new AdbOperationException(
                        "ADB_PAIRING_FAILED",
                        "Wireless ADB pairing was not completed successfully.",
                        true);
            }

            // Exactly one TLS authentication retry after successful pairing.
            try {
                return Objects.requireNonNull(
                        authenticator.authenticate(candidate, signal),
                        "Authenticator returned a null connection");
            } catch (AdbOperationException retryFailure) {
                if (signal.isCanceled()) throw new OperationCanceledException();
                throw new AdbOperationException(
                        "ADB_PAIRING_RETRY_FAILED",
                        "Pairing completed, but Wireless TLS authentication still failed.",
                        retryFailure.isRetryable(),
                        retryFailure);
            }
        }
    }

    private AdbMdnsDiscovery.Endpoint selectPairingEndpoint(
            NetworkTransportSelector.Candidate connectionCandidate,
            CancellationSignal signal) {

        List<AdbMdnsDiscovery.Endpoint> endpoints =
                transportSelector.resolvePairingCandidates(signal);

        if (endpoints == null || endpoints.isEmpty()) return null;

        String expectedHost = connectionCandidate.getHost()
                .trim().toLowerCase(Locale.ROOT);

        AdbMdnsDiscovery.Endpoint matching = null;
        int matches = 0;

        for (AdbMdnsDiscovery.Endpoint endpoint : endpoints) {
            if (endpoint == null || endpoint.getHost() == null) continue;
            if (expectedHost.equals(
                    endpoint.getHost().trim().toLowerCase(Locale.ROOT))) {
                matching = endpoint;
                matches++;
            }
        }

        if (matches == 1) return matching;
        if (matches > 1) return null;

        return endpoints.size() == 1 ? endpoints.get(0) : null;
    }

    private static void closeQuietly(AuthenticatedAdbConnection connection) {
        if (connection == null) return;
        try {
            connection.close();
        } catch (RuntimeException ignored) {
            // Cleanup must not replace the operation result.
        }
    }

    private static final class AttemptOutcome {
        final StartResult result;
        final AdbOperationException authenticationError;

        AttemptOutcome(StartResult result, AdbOperationException authenticationError) {
            this.result = result;
            this.authenticationError = authenticationError;
        }
    }

    private boolean awaitBinder(CancellationSignal signal)
            throws InterruptedException {
        Object binderLock = new Object();

        ShizukuClient.Listener listener = new ShizukuClient.Listener() {
            @Override
            public void onStateChanged(
                    dev.dspaula.ext.runtime.shizuku.ShizukuState state) {
                synchronized (binderLock) {
                    binderLock.notifyAll();
                }
            }

            @Override
            public void onPermissionResult(int requestCode, int grantResult) {
                // Permission results do not determine Binder availability.
            }
        };

        long deadline = SystemClock.elapsedRealtime() + BINDER_TIMEOUT_MILLIS;
        try {
            shizukuClient.addListener(listener);
            while (true) {
                signal.throwIfCanceled();
                if (shizukuClient.isBinderAlive()) return true;

                long remaining = deadline - SystemClock.elapsedRealtime();
                if (remaining <= 0) return false;

                synchronized (binderLock) {
                    if (shizukuClient.isBinderAlive()) return true;
                    binderLock.wait(Math.min(remaining, BINDER_POLL_INTERVAL_MILLIS));
                }
            }
        } finally {
            shizukuClient.removeListener(listener);
        }
    }

    private static StartResult failure(AdbOperationException exception) {
        OperationError error = new OperationError(
                exception.getCode(), exception.getMessage(), exception);
        return exception.isRetryable()
                ? StartResult.retryableFailure(error)
                : StartResult.permanentFailure(error);
    }

    private static StartResult retryable(String code, String message) {
        return StartResult.retryableFailure(new OperationError(code, message));
    }
}
