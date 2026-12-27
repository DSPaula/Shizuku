package dev.dspaula.ext.features.network;

import android.os.CancellationSignal;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class NetworkTransportSelectorTest {

    @Test
    public void tcpCandidatePrecedesWirelessCandidates() {
        FakePreferences preferences = new FakePreferences(true, 37123);
        FakeAvailability availability = new FakeAvailability(true, true);
        FakeProbe probe = new FakeProbe(true);
        FakeMdns mdns = new FakeMdns(
                new AdbMdnsDiscovery.Endpoint("192.168.1.20", 42111));

        NetworkTransportSelector selector =
                new NetworkTransportSelector(preferences, availability, probe, mdns);

        List<NetworkTransportSelector.Candidate> candidates =
                selector.resolveCandidates("192.168.1.10", 1500, new CancellationSignal());

        assertEquals(2, candidates.size());
        assertEquals(NetworkTransportSelector.Transport.TCP_CLASSIC,
                candidates.get(0).getTransport());
        assertEquals("192.168.1.10", candidates.get(0).getHost());
        assertEquals(37123, candidates.get(0).getPort());
        assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                candidates.get(1).getTransport());
        assertEquals("192.168.1.20", candidates.get(1).getHost());
        assertEquals(42111, candidates.get(1).getPort());
        assertEquals(Arrays.asList("tcp-probe", "wireless-discovery"), events);
    }

    @Test
    public void unreachableTcpFallsBackToWireless() {
        FakePreferences preferences = new FakePreferences(true, 37123);
        FakeAvailability availability = new FakeAvailability(true, true);
        FakeProbe probe = new FakeProbe(false);
        FakeMdns mdns = new FakeMdns(
                new AdbMdnsDiscovery.Endpoint("192.168.1.20", 42111));

        NetworkTransportSelector selector =
                new NetworkTransportSelector(preferences, availability, probe, mdns);

        List<NetworkTransportSelector.Candidate> candidates =
                selector.resolveCandidates("192.168.1.10", 1500, new CancellationSignal());

        assertEquals(1, candidates.size());
        assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                candidates.get(0).getTransport());
        assertEquals(Arrays.asList("tcp-probe", "wireless-discovery"), events);
    }

    @Test
    public void disabledTcpDoesNotProbeRememberedPort() {
        FakePreferences preferences = new FakePreferences(false, 37123);
        FakeAvailability availability = new FakeAvailability(true, true);
        FakeProbe probe = new FakeProbe(true);
        FakeMdns mdns = new FakeMdns(
                new AdbMdnsDiscovery.Endpoint("192.168.1.20", 42111));

        NetworkTransportSelector selector =
                new NetworkTransportSelector(preferences, availability, probe, mdns);

        List<NetworkTransportSelector.Candidate> candidates =
                selector.resolveCandidates("192.168.1.10", 1500, new CancellationSignal());

        assertEquals(1, candidates.size());
        assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                candidates.get(0).getTransport());
        assertEquals(Collections.singletonList("wireless-discovery"), events);
        assertEquals(0, probe.callCount);
    }

    @Test
    public void cancellationDuringTcpProbePreventsWirelessDiscovery() {
        FakePreferences preferences = new FakePreferences(true, 37123);
        FakeMdns mdns = new FakeMdns();
        CancellationSignal cancellationSignal = new CancellationSignal();

        FakeProbe probe = new FakeProbe(true) {
            @Override
            public boolean isListenerReachable(
                    String host, int port, int timeoutMillis,
                    CancellationSignal signal) {
                callCount++;
                events.add("tcp-probe");
                cancellationSignal.cancel();
                return true;
            }
        };

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(true, true),
                probe,
                mdns);

        assertThrows(
                android.os.OperationCanceledException.class,
                () -> selector.resolveCandidates(
                        "192.168.1.10", 1500, cancellationSignal));

        assertEquals(1, probe.callCount);
        assertEquals(0, mdns.connectionDiscoveryCount);
        assertEquals(0, mdns.pairingDiscoveryCount);
    }

    @Test
    public void cancelledOperationDoesNotProbeOrDiscover() {
        FakePreferences preferences = new FakePreferences(true, 37123);
        FakeProbe probe = new FakeProbe(true);
        FakeMdns mdns = new FakeMdns();

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(true, true),
                probe,
                mdns);

        CancellationSignal cancellationSignal = new CancellationSignal();
        cancellationSignal.cancel();

        assertThrows(
                android.os.OperationCanceledException.class,
                () -> selector.resolveCandidates(
                        "192.168.1.10", 1500, cancellationSignal));

        assertEquals(0, probe.callCount);
        assertEquals(0, mdns.connectionDiscoveryCount);
        assertEquals(0, mdns.pairingDiscoveryCount);
    }

    @Test
    public void unavailableMulticastSkipsWirelessDiscovery() {
        FakePreferences preferences = new FakePreferences(false, 37123);
        FakeMdns mdns = new FakeMdns(
                new AdbMdnsDiscovery.Endpoint("192.168.1.20", 42111));

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(true, false),
                new FakeProbe(true),
                mdns);

        List<NetworkTransportSelector.Candidate> candidates =
                selector.resolveCandidates(
                        "192.168.1.10", 1500, new CancellationSignal());

        assertTrue(candidates.isEmpty());
        assertEquals(0, mdns.connectionDiscoveryCount);
        assertEquals(0, mdns.pairingDiscoveryCount);
    }

    @Test
    public void connectionResolutionNeverUsesPairingDiscovery() {
        FakePreferences preferences = new FakePreferences(false, 37123);
        FakeMdns mdns = new FakeMdns(
                new AdbMdnsDiscovery.Endpoint("192.168.1.20", 42111));

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(true, true),
                new FakeProbe(false),
                mdns);

        selector.resolveCandidates(
                "192.168.1.10", 1500, new CancellationSignal());

        assertEquals(1, mdns.connectionDiscoveryCount);
        assertEquals(0, mdns.pairingDiscoveryCount);
    }

    @Test
    public void resolvingCandidatesDoesNotPersistTcpPort() {
        FakePreferences preferences = new FakePreferences(true, 37123);
        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(false, false),
                new FakeProbe(true),
                new FakeMdns());

        List<NetworkTransportSelector.Candidate> candidates =
                selector.resolveCandidates("192.168.1.10", 1500, new CancellationSignal());

        assertEquals(1, candidates.size());
        assertEquals(0, preferences.writeCount);
        assertEquals(37123, preferences.lastAuthenticatedPort);
    }

    @Test
    public void authenticationCallbackPersistsOnlyTcpCandidate() {
        FakePreferences preferences = new FakePreferences(true, 37123);
        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(false, false),
                new FakeProbe(true),
                new FakeMdns());

        NetworkTransportSelector.Candidate tcp =
                selector.resolveCandidates(
                        "192.168.1.10", 1500, new CancellationSignal()).get(0);

        selector.onAuthenticationSucceeded(tcp);

        assertEquals(37123, preferences.lastAuthenticatedPort);
        assertEquals(1, preferences.writeCount);
    }

    @Test
    public void wirelessAuthenticationDoesNotPersistTcpPort() {
        FakePreferences preferences = new FakePreferences(false, 37123);
        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new FakeAvailability(true, true),
                new FakeProbe(false),
                new FakeMdns(
                        new AdbMdnsDiscovery.Endpoint("192.168.1.20", 42111)));

        NetworkTransportSelector.Candidate wireless =
                selector.resolveCandidates(
                        "192.168.1.10", 1500, new CancellationSignal()).get(0);

        selector.onAuthenticationSucceeded(wireless);

        assertEquals(37123, preferences.lastAuthenticatedPort);
        assertEquals(0, preferences.writeCount);
    }

    private static final List<String> events = new ArrayList<>();

    private static final class FakePreferences implements NetworkPreferences {
        private final boolean tcpEnabled;
        int lastAuthenticatedPort;
        int writeCount;

        FakePreferences(boolean tcpEnabled, int port) {
            this.tcpEnabled = tcpEnabled;
            this.lastAuthenticatedPort = port;
            events.clear();
        }

        @Override public boolean isTcpModeEnabled() { return tcpEnabled; }
        @Override public void setTcpModeEnabled(boolean enabled) { }
        @Override public int getLastAuthenticatedTcpPort() {
            return lastAuthenticatedPort;
        }
        @Override public void setLastAuthenticatedTcpPort(int port) {
            lastAuthenticatedPort = port;
            writeCount++;
        }
        @Override public void clearLastAuthenticatedTcpPort() {
            lastAuthenticatedPort = 0;
        }
    }

    private static final class FakeAvailability implements NetworkAvailability {
        private final boolean network;
        private final boolean multicast;

        FakeAvailability(boolean network, boolean multicast) {
            this.network = network;
            this.multicast = multicast;
        }

        @Override public boolean isNetworkAvailable() { return network; }
        @Override public boolean isWifiConnected() { return network; }
        @Override public boolean isMulticastDiscoveryAvailable() { return multicast; }
    }

    private static class FakeProbe implements TcpEndpointProbe {
        private final boolean reachable;
        int callCount;

        FakeProbe(boolean reachable) {
            this.reachable = reachable;
        }

        @Override
        public boolean isListenerReachable(
                String host, int port, int timeoutMillis,
                CancellationSignal cancellationSignal) {
            callCount++;
            events.add("tcp-probe");
            return reachable;
        }
    }

    private static final class FakeMdns implements AdbMdnsDiscovery {
        private final List<Endpoint> endpoints;
        int connectionDiscoveryCount;
        int pairingDiscoveryCount;

        FakeMdns(Endpoint... endpoints) {
            this.endpoints = Arrays.asList(endpoints);
        }

        @Override
        public List<Endpoint> discoverPairingEndpoints(
                CancellationSignal cancellationSignal) {
            pairingDiscoveryCount++;
            return Collections.emptyList();
        }

        @Override
        public List<Endpoint> discoverConnectionEndpoints(
                CancellationSignal cancellationSignal) {
            connectionDiscoveryCount++;
            events.add("wireless-discovery");
            return endpoints;
        }
    }

    @Test
    public void tcpCandidateValidatesHostAndPort() {
        NetworkTransportSelector.Candidate candidate =
                NetworkTransportSelector.tcpCandidate(" 127.0.0.1 ", 5555);
        assertEquals(NetworkTransportSelector.Transport.TCP_CLASSIC, candidate.getTransport());
        assertEquals("127.0.0.1", candidate.getHost());
        assertEquals(5555, candidate.getPort());

        assertThrows(IllegalArgumentException.class,
                () -> NetworkTransportSelector.tcpCandidate("   ", 5555));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkTransportSelector.tcpCandidate("127.0.0.1", 0));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkTransportSelector.tcpCandidate("127.0.0.1", 65536));
    }
}
