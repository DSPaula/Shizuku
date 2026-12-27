package dev.dspaula.ext.features.network;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Resolves eligible network endpoints in the required transport priority.
 *
 * <p>Classic TCP is considered first when explicitly enabled and its
 * remembered authenticated port still has a reachable listener.
 * Wireless TLS discovery is used as the fallback.</p>
 *
 * <p>Endpoint reachability is not ADB authentication. The caller must
 * authenticate every candidate before using it to launch the server.</p>
 */
public final class NetworkTransportSelector {

    public enum Transport {
        TCP_CLASSIC,
        WIRELESS_TLS
    }

    public static final class Candidate {
        private final Transport transport;
        private final String host;
        private final int port;

        private Candidate(Transport transport, String host, int port) {
            this.transport = transport;
            this.host = host;
            this.port = port;
        }

        @NonNull
        public Transport getTransport() {
            return transport;
        }

        @NonNull
        public String getHost() {
            return host;
        }

        public int getPort() {
            return port;
        }
    }

    private final NetworkPreferences preferences;
    private final TcpAuthenticationRecorder authenticationRecorder;
    private final NetworkAvailability availability;
    private final TcpEndpointProbe tcpProbe;
    private final AdbMdnsDiscovery mdnsDiscovery;

    public NetworkTransportSelector(
            @NonNull NetworkPreferences preferences,
            @NonNull NetworkAvailability availability,
            @NonNull TcpEndpointProbe tcpProbe,
            @NonNull AdbMdnsDiscovery mdnsDiscovery) {
        this.preferences = Objects.requireNonNull(preferences);
        this.authenticationRecorder =
                new TcpAuthenticationRecorder(this.preferences);
        this.availability = Objects.requireNonNull(availability);
        this.tcpProbe = Objects.requireNonNull(tcpProbe);
        this.mdnsDiscovery = Objects.requireNonNull(mdnsDiscovery);
    }

    /** Whether a local transport currently qualifies for Wireless mDNS discovery. */
    public boolean isWirelessDiscoveryAvailable() {
        return NetworkTransportPolicy.shouldDiscoverWireless(availability);
    }

    /**
     * Records a TCP endpoint after the caller has successfully completed
     * the ADB authentication handshake.
     *
     * <p>Call this only after authentication succeeds, never after a
     * reachability probe or an unsuccessful handshake.</p>
     */
    public void onAuthenticationSucceeded(@NonNull Candidate candidate) {
        Objects.requireNonNull(candidate, "candidate");

        if (candidate.getTransport() == Transport.TCP_CLASSIC) {
            authenticationRecorder.onAuthenticationSucceeded(candidate.getPort());
        }
    }

    /**
     * Resolves candidates in TCP-first, Wireless-fallback order.
     *
     * @param tcpHost host used by the classic TCP endpoint
     * @param tcpTimeoutMillis bounded TCP listener probe timeout
     * @param cancellationSignal operation cancellation signal
     */
    @NonNull
    public List<Candidate> resolveTcpCandidates(
            @NonNull String tcpHost,
            int tcpTimeoutMillis,
            @NonNull CancellationSignal cancellationSignal) {
        validateArguments(tcpHost, tcpTimeoutMillis, cancellationSignal);
        cancellationSignal.throwIfCanceled();

        List<Candidate> candidates = new ArrayList<>();
        if (NetworkTransportPolicy.shouldAttemptTcp(preferences)) {
            int port = preferences.getLastAuthenticatedTcpPort();
            if (tcpProbe.isListenerReachable(
                    tcpHost, port, tcpTimeoutMillis, cancellationSignal)) {
                candidates.add(new Candidate(
                        Transport.TCP_CLASSIC, tcpHost, port));
            }
        }
        cancellationSignal.throwIfCanceled();
        return Collections.unmodifiableList(candidates);
    }

    @NonNull
    public List<Candidate> resolveWirelessCandidates(
            @NonNull CancellationSignal cancellationSignal) {
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        cancellationSignal.throwIfCanceled();

        List<Candidate> candidates = new ArrayList<>();
        if (isWirelessDiscoveryAvailable()) {
            for (AdbMdnsDiscovery.Endpoint endpoint :
                    mdnsDiscovery.discoverConnectionEndpoints(cancellationSignal)) {
                candidates.add(new Candidate(
                        Transport.WIRELESS_TLS,
                        endpoint.getHost(),
                        endpoint.getPort()));
            }
        }

        cancellationSignal.throwIfCanceled();
        return Collections.unmodifiableList(candidates);
    }

    /**
     * Resolves both transports in priority order without preparing Wireless
     * Debugging. Runtime orchestration may use the split methods to prepare
     * Wireless only after classic TCP has been attempted.
     */
    @NonNull
    public List<Candidate> resolveCandidates(
            @NonNull String tcpHost,
            int tcpTimeoutMillis,
            @NonNull CancellationSignal cancellationSignal) {
        List<Candidate> candidates = new ArrayList<>(
                resolveTcpCandidates(tcpHost, tcpTimeoutMillis, cancellationSignal));
        candidates.addAll(resolveWirelessCandidates(cancellationSignal));
        return Collections.unmodifiableList(candidates);
    }

    private static void validateArguments(
            String tcpHost,
            int tcpTimeoutMillis,
            CancellationSignal cancellationSignal) {
        Objects.requireNonNull(tcpHost, "tcpHost");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (tcpHost.trim().isEmpty()) {
            throw new IllegalArgumentException("TCP host must not be empty");
        }
        if (tcpTimeoutMillis <= 0) {
            throw new IllegalArgumentException("TCP timeout must be positive");
        }
    }

    /**
     * Resolves Wireless ADB pairing endpoints independently from connect endpoints.
     */
    public java.util.List<AdbMdnsDiscovery.Endpoint> resolvePairingCandidates(
            android.os.CancellationSignal signal) {
        signal.throwIfCanceled();
        return mdnsDiscovery.discoverPairingEndpoints(signal);
    }

    @NonNull
    public static Candidate tcpCandidate(@NonNull String host, int port) {
        Objects.requireNonNull(host, "host");
        String trimmedHost = host.trim();
        if (trimmedHost.isEmpty()) {
            throw new IllegalArgumentException("TCP host must not be empty");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("TCP port must be between 1 and 65535");
        }
        return new Candidate(Transport.TCP_CLASSIC, trimmedHost, port);
    }

}
