package dev.dspaula.ext.runtime.start.adb;

import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;
import dev.dspaula.ext.features.network.AdbMdnsDiscovery;
import dev.dspaula.ext.features.network.NetworkPreferences;
import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.features.network.TcpEndpointProbe;
import dev.dspaula.ext.runtime.start.WirelessDebuggingPreparer;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketReader;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbStreamClient;

/**
 * Explicitly enables or verifies classic ADB TCP mode on a user-selected port.
 *
 * <p>Never invoked automatically: only runs after explicit user consent.
 * Always authenticates the resulting TCP endpoint before remembering it.</p>
 */
public final class AdbTcpModeActivator {

    private static final String LOG_TAG = "TcpMode";
    private static final int LOCAL_STREAM_ID = 1;
    private static final int EXISTING_PROBE_TIMEOUT_MILLIS = 1_500;
    private static final int POLL_PROBE_TIMEOUT_MILLIS = 500;
    private static final long DEFAULT_POLL_TIMEOUT_MILLIS = 6_000L;
    private static final long DEFAULT_POLL_INTERVAL_MILLIS = 250L;

    public static final class Result {
        private final boolean success;
        private final boolean cancelled;
        private final boolean alreadyListening;
        private final int port;
        private final String errorCode;
        private final String message;

        private Result(
                boolean success,
                boolean cancelled,
                boolean alreadyListening,
                int port,
                String errorCode,
                String message) {
            this.success = success;
            this.cancelled = cancelled;
            this.alreadyListening = alreadyListening;
            this.port = port;
            this.errorCode = errorCode;
            this.message = message;
        }

        public static Result activated(int port, boolean alreadyListening) {
            return new Result(true, false, alreadyListening, port, null, null);
        }

        public static Result cancelled() {
            return new Result(false, true, false, 0, "CANCELLED", "TCP activation cancelled.");
        }

        public static Result failure(@NonNull String errorCode, @NonNull String message) {
            return new Result(
                    false,
                    false,
                    false,
                    0,
                    Objects.requireNonNull(errorCode),
                    Objects.requireNonNull(message));
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public boolean isAlreadyListening() {
            return alreadyListening;
        }

        public int getPort() {
            return port;
        }

        @Nullable
        public String getErrorCode() {
            return errorCode;
        }

        @Nullable
        public String getMessage() {
            return message;
        }
    }

    private final NetworkPreferences networkPreferences;
    private final NetworkTransportSelector transportSelector;
    private final TcpEndpointProbe tcpProbe;
    private final AdbTransportAuthenticator authenticator;
    private final WirelessDebuggingPreparer wirelessDebuggingPreparer;
    @Nullable
    private final PairingCodeProvider pairingCodeProvider;
    private final String tcpHost;
    @Nullable
    private final DiagnosticLog diagnosticLog;
    private final long pollTimeoutMillis;
    private final long pollIntervalMillis;

    public AdbTcpModeActivator(
            @NonNull NetworkPreferences networkPreferences,
            @NonNull NetworkTransportSelector transportSelector,
            @NonNull TcpEndpointProbe tcpProbe,
            @NonNull AdbTransportAuthenticator authenticator,
            @NonNull WirelessDebuggingPreparer wirelessDebuggingPreparer,
            @Nullable PairingCodeProvider pairingCodeProvider,
            @NonNull String tcpHost,
            @Nullable DiagnosticLog diagnosticLog) {
        this(
                networkPreferences,
                transportSelector,
                tcpProbe,
                authenticator,
                wirelessDebuggingPreparer,
                pairingCodeProvider,
                tcpHost,
                diagnosticLog,
                DEFAULT_POLL_TIMEOUT_MILLIS,
                DEFAULT_POLL_INTERVAL_MILLIS);
    }

    public AdbTcpModeActivator(
            @NonNull NetworkPreferences networkPreferences,
            @NonNull NetworkTransportSelector transportSelector,
            @NonNull TcpEndpointProbe tcpProbe,
            @NonNull AdbTransportAuthenticator authenticator,
            @NonNull WirelessDebuggingPreparer wirelessDebuggingPreparer,
            @Nullable PairingCodeProvider pairingCodeProvider,
            @NonNull String tcpHost,
            @Nullable DiagnosticLog diagnosticLog,
            long pollTimeoutMillis,
            long pollIntervalMillis) {
        this.networkPreferences = Objects.requireNonNull(networkPreferences);
        this.transportSelector = Objects.requireNonNull(transportSelector);
        this.tcpProbe = Objects.requireNonNull(tcpProbe);
        this.authenticator = Objects.requireNonNull(authenticator);
        this.wirelessDebuggingPreparer = Objects.requireNonNull(wirelessDebuggingPreparer);
        this.pairingCodeProvider = pairingCodeProvider;
        if (tcpHost == null || tcpHost.trim().isEmpty()) {
            throw new IllegalArgumentException("tcpHost must not be empty");
        }
        this.tcpHost = tcpHost.trim();
        this.diagnosticLog = diagnosticLog;
        if (pollTimeoutMillis <= 0 || pollIntervalMillis <= 0) {
            throw new IllegalArgumentException("Polling timings must be positive");
        }
        this.pollTimeoutMillis = pollTimeoutMillis;
        this.pollIntervalMillis = pollIntervalMillis;
    }

    @NonNull
    public Result activate(int port, @NonNull CancellationSignal signal) {
        Objects.requireNonNull(signal, "signal");
        if (port < 1 || port > 65535) {
            return Result.failure("INVALID_TCP_PORT", "TCP port must be between 1 and 65535.");
        }

        try {
            signal.throwIfCanceled();
            NetworkTransportSelector.Candidate tcpCandidate =
                    NetworkTransportSelector.tcpCandidate(tcpHost, port);

            if (tcpProbe.isListenerReachable(
                    tcpHost, port, EXISTING_PROBE_TIMEOUT_MILLIS, signal)) {
                log("Existing TCP listener detected on " + tcpHost + ":" + port + "; authenticating.");
                authenticateAndClose(tcpCandidate, signal);
                networkPreferences.setTcpModeEnabled(true);
                networkPreferences.setLastAuthenticatedTcpPort(port);
                log("Authenticated existing ADB TCP port " + port + ".");
                return Result.activated(port, true);
            }

            if (!transportSelector.isWirelessDiscoveryAvailable()) {
                return Result.failure(
                        "WIRELESS_UNAVAILABLE",
                        "A local Wi-Fi or Ethernet connection is required to enable ADB TCP mode.");
            }

            wirelessDebuggingPreparer.prepare(signal);
            List<NetworkTransportSelector.Candidate> wirelessCandidates =
                    transportSelector.resolveWirelessCandidates(signal);
            if (wirelessCandidates.isEmpty()) {
                return Result.failure(
                        "NO_WIRELESS_ENDPOINT",
                        "No Wireless Debugging endpoint was discovered. Enable Wireless Debugging and pair first.");
            }

            AuthenticatedAdbConnection wirelessConnection = authenticateWireless(
                    wirelessCandidates, signal);

            boolean[] openAttempted = {false};
            StringBuilder output = new StringBuilder();
            try {
                log("Sending tcpip:" + port + " over Wireless ADB.");
                AdbStreamClient stream = new AdbStreamClient(
                        new AdbPacketReader(wirelessConnection.getInputStream()),
                        new AdbPacketWriter(wirelessConnection.getOutputStream()),
                        LOCAL_STREAM_ID,
                        wirelessConnection.getMaxData());
                stream.execute(
                        "tcpip:" + port,
                        signal,
                        data -> output.append(new String(data, StandardCharsets.UTF_8)),
                        () -> openAttempted[0] = true);
            } catch (IOException ioEx) {
                if (signal.isCanceled()) {
                    throw new OperationCanceledException();
                }
                if (!openAttempted[0]) {
                    log("Failed to send tcpip:" + port + ": " + ioEx.getMessage());
                    return Result.failure(
                            "ADB_TCPIP_FAILED",
                            "Failed to send tcpip:" + port + " to adbd.");
                }
            } finally {
                closeQuietly(wirelessConnection);
            }

            String streamOut = output.toString().trim();
            if (!streamOut.isEmpty()) {
                log("adbd response: " + streamOut);
            }

            if (!waitAndAuthenticateTcp(tcpCandidate, signal)) {
                log("Timed out waiting for ADB TCP listener on port " + port + ".");
                return Result.failure(
                        "TCP_LISTENER_TIMEOUT",
                        "adbd did not expose TCP port " + port + " in time.");
            }

            networkPreferences.setTcpModeEnabled(true);
            networkPreferences.setLastAuthenticatedTcpPort(port);
            log("ADB TCP port " + port + " activated and authenticated.");
            return Result.activated(port, false);

        } catch (OperationCanceledException cancelled) {
            log("TCP mode activation cancelled.");
            return Result.cancelled();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Result.cancelled();
        } catch (AdbOperationException adbEx) {
            if (signal.isCanceled()) {
                return Result.cancelled();
            }
            log("TCP activation failed (" + adbEx.getCode() + "): " + adbEx.getMessage());
            return Result.failure(adbEx.getCode(), adbEx.getMessage());
        } catch (RuntimeException ex) {
            if (signal.isCanceled()) {
                return Result.cancelled();
            }
            log("Unexpected TCP activation error: " + ex.getMessage());
            return Result.failure(
                    "TCP_ACTIVATION_ERROR",
                    ex.getMessage() != null ? ex.getMessage() : "Unexpected error.");
        }
    }

    private AuthenticatedAdbConnection authenticateWireless(
            List<NetworkTransportSelector.Candidate> candidates,
            CancellationSignal signal) throws AdbOperationException {
        AdbOperationException lastFailure = null;
        boolean pairingAttempted = false;

        for (NetworkTransportSelector.Candidate candidate : candidates) {
            signal.throwIfCanceled();
            try {
                return Objects.requireNonNull(
                        authenticator.authenticate(candidate, signal),
                        "Authenticator returned null connection");
            } catch (AdbOperationException firstFailure) {
                if (signal.isCanceled()) {
                    throw new OperationCanceledException();
                }
                if (pairingAttempted
                        || pairingCodeProvider == null
                        || !"ADB_PAIRING_REQUIRED".equals(firstFailure.getCode())) {
                    lastFailure = firstFailure;
                    continue;
                }

                pairingAttempted = true;
                AdbMdnsDiscovery.Endpoint pairingEndpoint =
                        selectPairingEndpoint(candidate, signal);
                if (pairingEndpoint == null) {
                    throw new AdbOperationException(
                            "ADB_PAIRING_ENDPOINT_AMBIGUOUS",
                            "Could not select an unambiguous Wireless ADB pairing endpoint.",
                            true,
                            firstFailure);
                }
                boolean paired = pairingCodeProvider.pair(
                        pairingEndpoint.getHost(),
                        pairingEndpoint.getPort(),
                        signal);
                if (signal.isCanceled()) {
                    throw new OperationCanceledException();
                }
                if (!paired) {
                    throw new AdbOperationException(
                            "ADB_PAIRING_FAILED",
                            "Wireless ADB pairing did not complete.",
                            true,
                            firstFailure);
                }
                return Objects.requireNonNull(
                        authenticator.authenticate(candidate, signal),
                        "Authenticator returned null connection");
            }
        }

        if (lastFailure != null) {
            throw lastFailure;
        }
        throw new AdbOperationException(
                "ADB_AUTHENTICATION_FAILED",
                "Could not authenticate any Wireless ADB endpoint.",
                true);
    }

    @Nullable
    private AdbMdnsDiscovery.Endpoint selectPairingEndpoint(
            NetworkTransportSelector.Candidate connectionCandidate,
            CancellationSignal signal) {
        List<AdbMdnsDiscovery.Endpoint> endpoints =
                transportSelector.resolvePairingCandidates(signal);
        if (endpoints == null || endpoints.isEmpty()) {
            return null;
        }

        String expectedHost = connectionCandidate.getHost().trim().toLowerCase(Locale.ROOT);
        AdbMdnsDiscovery.Endpoint matching = null;
        int matches = 0;
        for (AdbMdnsDiscovery.Endpoint endpoint : endpoints) {
            if (endpoint == null || endpoint.getHost() == null) {
                continue;
            }
            if (expectedHost.equals(endpoint.getHost().trim().toLowerCase(Locale.ROOT))) {
                matching = endpoint;
                matches++;
            }
        }
        if (matches == 1) {
            return matching;
        }
        if (matches > 1) {
            return null;
        }
        return endpoints.size() == 1 ? endpoints.get(0) : null;
    }

    private boolean waitAndAuthenticateTcp(
            NetworkTransportSelector.Candidate tcpCandidate,
            CancellationSignal signal)
            throws InterruptedException, AdbOperationException {
        long deadline = SystemClock.elapsedRealtime() + pollTimeoutMillis;
        AdbOperationException lastConnFailure = null;

        while (true) {
            signal.throwIfCanceled();
            if (tcpProbe.isListenerReachable(
                    tcpCandidate.getHost(),
                    tcpCandidate.getPort(),
                    POLL_PROBE_TIMEOUT_MILLIS,
                    signal)) {
                try {
                    authenticateAndClose(tcpCandidate, signal);
                    return true;
                } catch (AdbOperationException connEx) {
                    if (!"ADB_CONNECTION_FAILED".equals(connEx.getCode())) {
                        throw connEx;
                    }
                    lastConnFailure = connEx;
                }
            }

            long remaining = deadline - SystemClock.elapsedRealtime();
            if (remaining <= 0) {
                if (lastConnFailure != null) {
                    throw lastConnFailure;
                }
                return false;
            }
            Thread.sleep(Math.min(pollIntervalMillis, remaining));
        }
    }

    private void authenticateAndClose(
            NetworkTransportSelector.Candidate candidate,
            CancellationSignal signal) throws AdbOperationException {
        AuthenticatedAdbConnection connection = Objects.requireNonNull(
                authenticator.authenticate(candidate, signal),
                "Authenticator returned null connection");
        closeQuietly(connection);
    }

    private static void closeQuietly(@Nullable AuthenticatedAdbConnection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void log(String message) {
        if (diagnosticLog != null) {
            diagnosticLog.log(LOG_TAG, message);
        }
    }
}
