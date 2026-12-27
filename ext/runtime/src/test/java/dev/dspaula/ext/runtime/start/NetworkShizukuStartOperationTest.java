package dev.dspaula.ext.runtime.start;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.os.CancellationSignal;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.List;

import dev.dspaula.ext.core.start.StartResult;
import dev.dspaula.ext.features.network.AdbMdnsDiscovery;
import dev.dspaula.ext.features.network.AndroidNsdMdnsDiscovery;
import dev.dspaula.ext.features.network.NetworkAvailability;
import dev.dspaula.ext.features.network.NetworkPreferences;
import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.features.network.TcpEndpointProbe;
import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.shizuku.ShizukuState;
import dev.dspaula.ext.runtime.start.adb.AdbOperationException;
import dev.dspaula.ext.runtime.start.adb.AdbServerLauncher;
import dev.dspaula.ext.runtime.start.adb.AdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.AuthenticatedAdbConnection;
import dev.dspaula.ext.runtime.start.adb.PairingCodeProvider;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class NetworkShizukuStartOperationTest {

    @Test
    public void tcpStartsShizukuWhenNsdIsUnavailable() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);

        int[] persistedPort = {0};
        int[] authenticationCount = {0};

        NetworkPreferences preferences = new NetworkPreferences() {
            @Override public boolean isTcpModeEnabled() { return true; }
            @Override public void setTcpModeEnabled(boolean enabled) { }
            @Override public int getLastAuthenticatedTcpPort() {
                return 37123;
            }
            @Override public void setLastAuthenticatedTcpPort(int port) {
                persistedPort[0] = port;
            }
            @Override public void clearLastAuthenticatedTcpPort() {
                persistedPort[0] = 0;
            }
        };

        AndroidNsdMdnsDiscovery unavailableNsd =
                new AndroidNsdMdnsDiscovery(new ContextWithoutNsd());

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new NetworkAvailability() {
                    @Override public boolean isNetworkAvailable() {
                        return true;
                    }
                    @Override public boolean isWifiConnected() {
                        return true;
                    }
                    @Override public boolean isMulticastDiscoveryAvailable() {
                        return true;
                    }
                },
                (host, port, timeout, signal) -> {
                    assertEquals("127.0.0.1", host);
                    assertEquals(37123, port);
                    return true;
                },
                unavailableNsd);

        NetworkShizukuStartOperation operation =
                new NetworkShizukuStartOperation(
                        client,
                        selector,
                        (candidate, signal) -> {
                            authenticationCount[0]++;
                            assertEquals(
                                    NetworkTransportSelector.Transport.TCP_CLASSIC,
                                    candidate.getTransport());
                            assertEquals("127.0.0.1", candidate.getHost());
                            assertEquals(37123, candidate.getPort());
                            return connection;
                        },
                        launcher,
                        "127.0.0.1");

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(1, authenticationCount[0]);
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
        assertEquals(37123, persistedPort[0]);
        assertTrue(client.isBinderAlive());
        assertEquals(0, client.listenerCount());
    }

    @Test
    public void returnsStructuredRetryableFailureWhenNoTransportIsAvailable() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);

        NetworkPreferences preferences = new NetworkPreferences() {
            @Override public boolean isTcpModeEnabled() { return false; }
            @Override public void setTcpModeEnabled(boolean enabled) { }
            @Override public int getLastAuthenticatedTcpPort() { return 37123; }
            @Override public void setLastAuthenticatedTcpPort(int port) { }
            @Override public void clearLastAuthenticatedTcpPort() { }
        };

        AndroidNsdMdnsDiscovery unavailableNsd =
                new AndroidNsdMdnsDiscovery(new ContextWithoutNsd());

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences,
                new NetworkAvailability() {
                    @Override public boolean isNetworkAvailable() {
                        return true;
                    }
                    @Override public boolean isWifiConnected() {
                        return true;
                    }
                    @Override public boolean isMulticastDiscoveryAvailable() {
                        return true;
                    }
                },
                (host, port, timeout, signal) -> {
                    fail("TCP probe must not run when TCP mode is disabled");
                    return false;
                },
                unavailableNsd);

        NetworkShizukuStartOperation operation =
                new NetworkShizukuStartOperation(
                        client,
                        selector,
                        (candidate, signal) -> {
                            fail("Authentication must not run without candidates");
                            return new FakeConnection();
                        },
                        launcher,
                        "127.0.0.1");

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertNotNull(result.getError());
        assertEquals("NO_ADB_ENDPOINT", result.getError().getCode());
        assertEquals(0, launcher.launchCount);
        assertEquals(0, client.listenerCount());
    }

    private static final class ContextWithoutNsd extends ContextWrapper {

        ContextWithoutNsd() {
            super(null);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public Object getSystemService(String name) {
            return null;
        }
    }

    @Test
    public void launchesAndConfirmsBinderThenClosesConnection() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);

        NetworkShizukuStartOperation operation = createOperation(
                client,
                (candidate, signal) -> connection,
                launcher);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
        assertTrue(client.isBinderAlive());
        assertEquals(0, client.listenerCount());
        assertEquals("launch", launcher.lastEvent);
    }

    @Test
    public void alreadyRunningDoesNotAuthenticateOrLaunch() {
        FakeClient client = new FakeClient();
        client.binderAlive = true;

        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);

        NetworkShizukuStartOperation operation = createOperation(
                client,
                (candidate, signal) -> {
                    fail("Authentication must not run when Binder is alive");
                    return connection;
                },
                launcher);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.ALREADY_RUNNING, result.getStatus());
        assertEquals(0, launcher.launchCount);
        assertEquals(0, connection.closeCount);
    }

    @Test
    public void authenticationFailureDoesNotLaunchOrPersistSuccessfulConnection() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);

        NetworkShizukuStartOperation operation = createOperation(
                client,
                (candidate, signal) -> {
                    throw new AdbOperationException(
                            "ADB_AUTH_FAILED", "Authentication rejected", true);
                },
                launcher);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertEquals("ADB_AUTH_FAILED", result.getError().getCode());
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void cancelledOperationDoesNotStartClientOrAuthenticate() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        CancellationSignal cancellation = new CancellationSignal();
        cancellation.cancel();

        NetworkShizukuStartOperation operation = createOperation(
                client,
                (candidate, signal) -> {
                    fail("Authentication must not run after cancellation");
                    return new FakeConnection();
                },
                launcher);

        StartResult result = operation.execute(cancellation);

        assertEquals(StartResult.Status.CANCELLED, result.getStatus());
        assertFalse(client.started);
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void launcherFailureClosesAuthenticatedConnection() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();

        AdbServerLauncher failingLauncher = (authenticated, signal) -> {
            assertSame(connection, authenticated);
            throw new AdbOperationException(
                    "ADB_SERVER_LAUNCH_FAILED", "Shell launch failed", true);
        };

        NetworkShizukuStartOperation operation = createOperation(
                client,
                (candidate, signal) -> connection,
                failingLauncher);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertEquals("ADB_SERVER_LAUNCH_FAILED", result.getError().getCode());
        assertEquals(1, connection.closeCount);
        assertFalse(client.isBinderAlive());
        assertEquals(0, client.listenerCount());
    }


    @Test
    public void tcpSuccessDoesNotPrepareOrDiscoverWireless() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] prepareCount = {0};
        int[] discoveryCount = {0};

        AdbMdnsDiscovery mdns = mdnsWithEndpoints(
                Collections.singletonList(
                        new AdbMdnsDiscovery.Endpoint("192.168.1.20", 37123)),
                () -> discoveryCount[0]++);

        NetworkTransportSelector selector = createSelector(
                true, true, (host, port, timeout, signal) -> true, mdns);

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client, selector,
                (candidate, signal) -> {
                    assertEquals(NetworkTransportSelector.Transport.TCP_CLASSIC,
                            candidate.getTransport());
                    return connection;
                },
                launcher, "127.0.0.1",
                signal -> prepareCount[0]++);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(0, prepareCount[0]);
        assertEquals(0, discoveryCount[0]);
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
    }

    @Test
    public void tcpAuthenticationFailurePreparesThenFallsBackToWirelessTls() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);
        List<String> events = new java.util.ArrayList<>();

        AdbMdnsDiscovery mdns = mdnsWithEndpoints(
                Collections.singletonList(
                        new AdbMdnsDiscovery.Endpoint("192.168.1.30", 45678)),
                () -> events.add("mdns"));

        NetworkTransportSelector selector = createSelector(
                true, true, (host, port, timeout, signal) -> true, mdns);

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client, selector,
                (candidate, signal) -> {
                    if (candidate.getTransport()
                            == NetworkTransportSelector.Transport.TCP_CLASSIC) {
                        events.add("tcp-auth");
                        throw new AdbOperationException(
                                "ADB_AUTH_FAILED", "TCP authentication rejected", true);
                    }

                    events.add("wireless-auth");
                    assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                            candidate.getTransport());
                    assertEquals("192.168.1.30", candidate.getHost());
                    assertEquals(45678, candidate.getPort());
                    return connection;
                },
                launcher, "127.0.0.1",
                signal -> events.add("prepare"));

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(4, events.size());
        assertEquals("tcp-auth", events.get(0));
        assertEquals("prepare", events.get(1));
        assertEquals("mdns", events.get(2));
        assertEquals("wireless-auth", events.get(3));
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
    }

    @Test
    public void unavailableLocalNetworkDoesNotPrepareOrDiscoverWireless() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] prepareCount = {0};
        int[] discoveryCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, false,
                (host, port, timeout, signal) -> {
                    fail("TCP probe must not run when TCP mode is disabled");
                    return false;
                },
                mdnsWithEndpoints(Collections.emptyList(),
                        () -> discoveryCount[0]++));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client, selector,
                (candidate, signal) -> {
                    fail("No candidate should be authenticated");
                    return new FakeConnection();
                },
                launcher, "127.0.0.1",
                signal -> prepareCount[0]++);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertEquals("NO_ADB_ENDPOINT", result.getError().getCode());
        assertEquals(0, prepareCount[0]);
        assertEquals(0, discoveryCount[0]);
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void wirelessFallbackRunsWhenTcpHasNoCandidate() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] prepareCount = {0};
        int[] authenticationCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithEndpoints(
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.40", 45679)),
                        () -> { }));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client, selector,
                (candidate, signal) -> {
                    authenticationCount[0]++;
                    assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                            candidate.getTransport());
                    return connection;
                },
                launcher, "127.0.0.1",
                signal -> prepareCount[0]++);

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(1, prepareCount[0]);
        assertEquals(1, authenticationCount[0]);
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
    }

    @Test
    public void wirelessDiscoveryContinuesWhenPreparationFails() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] discoveryCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithEndpoints(
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.50", 45680)),
                        () -> discoveryCount[0]++));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client, selector,
                (candidate, signal) -> {
                    assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                            candidate.getTransport());
                    return connection;
                },
                launcher, "127.0.0.1",
                signal -> {
                    throw new AdbOperationException(
                            "ADB_WIFI_ENABLE_FAILED", "Could not enable Wireless", true);
                });

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(1, discoveryCount[0]);
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
    }


    @Test
    public void wirelessPairingUsesPairingEndpointThenRetriesTlsExactlyOnce() {
        FakeClient client = new FakeClient();
        FakeConnection connection = new FakeConnection();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] authenticationCount = {0};
        int[] pairingCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithPairingAndConnectionEndpoints(
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.60", 37123)),
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.60", 45678))));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client,
                selector,
                (candidate, signal) -> {
                    authenticationCount[0]++;
                    assertEquals(NetworkTransportSelector.Transport.WIRELESS_TLS,
                            candidate.getTransport());
                    if (authenticationCount[0] == 1) {
                        throw new AdbOperationException(
                                "ADB_PAIRING_REQUIRED", "Pairing required", false);
                    }
                    return connection;
                },
                launcher,
                "127.0.0.1",
                signal -> { },
                (host, port, signal) -> {
                    pairingCount[0]++;
                    assertEquals("192.168.1.60", host);
                    assertEquals(37123, port);
                    assertFalse(signal.isCanceled());
                    return true;
                });

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.STARTED, result.getStatus());
        assertEquals(2, authenticationCount[0]);
        assertEquals(1, pairingCount[0]);
        assertEquals(1, launcher.launchCount);
        assertEquals(1, connection.closeCount);
    }

    @Test
    public void failedWirelessPairingDoesNotRetryTlsOrLaunch() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] authenticationCount = {0};
        int[] pairingCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithPairingAndConnectionEndpoints(
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.61", 37124)),
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.61", 45679))));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client,
                selector,
                (candidate, signal) -> {
                    authenticationCount[0]++;
                    throw new AdbOperationException(
                            "ADB_PAIRING_REQUIRED", "Pairing required", false);
                },
                launcher,
                "127.0.0.1",
                signal -> { },
                (host, port, signal) -> {
                    pairingCount[0]++;
                    assertEquals("192.168.1.61", host);
                    assertEquals(37124, port);
                    return false;
                });

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertEquals("ADB_PAIRING_FAILED", result.getError().getCode());
        assertEquals(1, authenticationCount[0]);
        assertEquals(1, pairingCount[0]);
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void tcpPairingRequiredNeverInvokesWirelessPairingProvider() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] pairingCount = {0};

        NetworkTransportSelector selector = createSelector(
                true, false,
                (host, port, timeout, signal) -> true,
                mdnsWithPairingAndConnectionEndpoints(
                        Collections.emptyList(), Collections.emptyList()));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client,
                selector,
                (candidate, signal) -> {
                    assertEquals(NetworkTransportSelector.Transport.TCP_CLASSIC,
                            candidate.getTransport());
                    throw new AdbOperationException(
                            "ADB_PAIRING_REQUIRED", "Pairing required", false);
                },
                launcher,
                "127.0.0.1",
                signal -> { },
                (host, port, signal) -> {
                    pairingCount[0]++;
                    return true;
                });

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.PERMANENT_FAILURE, result.getStatus());
        assertEquals("ADB_PAIRING_REQUIRED", result.getError().getCode());
        assertEquals(0, pairingCount[0]);
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void ambiguousPairingEndpointsDoNotInvokeProvider() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] pairingCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithPairingAndConnectionEndpoints(
                        java.util.Arrays.asList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.71", 37125),
                                new AdbMdnsDiscovery.Endpoint("192.168.1.72", 37126)),
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.80", 45680))));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client,
                selector,
                (candidate, signal) -> {
                    throw new AdbOperationException(
                            "ADB_PAIRING_REQUIRED", "Pairing required", false);
                },
                launcher,
                "127.0.0.1",
                signal -> { },
                (host, port, signal) -> {
                    pairingCount[0]++;
                    return true;
                });

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertEquals("ADB_PAIRING_ENDPOINT_AMBIGUOUS", result.getError().getCode());
        assertEquals(0, pairingCount[0]);
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void pairingIsAttemptedAtMostOnceAcrossWirelessCandidates() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        int[] authenticationCount = {0};
        int[] pairingCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithPairingAndConnectionEndpoints(
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.90", 37127)),
                        java.util.Arrays.asList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.90", 45681),
                                new AdbMdnsDiscovery.Endpoint("192.168.1.91", 45682))));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client,
                selector,
                (candidate, signal) -> {
                    authenticationCount[0]++;
                    if (authenticationCount[0] == 1
                            || authenticationCount[0] == 3) {
                        throw new AdbOperationException(
                                "ADB_PAIRING_REQUIRED", "Pairing required", false);
                    }
                    throw new AdbOperationException(
                            "ADB_AUTH_FAILED", "TLS retry rejected", true);
                },
                launcher,
                "127.0.0.1",
                signal -> { },
                (host, port, signal) -> {
                    pairingCount[0]++;
                    assertEquals("192.168.1.90", host);
                    assertEquals(37127, port);
                    return true;
                });

        StartResult result = operation.execute(new CancellationSignal());

        assertEquals(StartResult.Status.RETRYABLE_FAILURE, result.getStatus());
        assertEquals("ADB_PAIRING_ALREADY_ATTEMPTED", result.getError().getCode());
        assertEquals(3, authenticationCount[0]);
        assertEquals(1, pairingCount[0]);
        assertEquals(0, launcher.launchCount);
    }

    @Test
    public void cancellationDuringPairingStopsBeforeTlsRetry() {
        FakeClient client = new FakeClient();
        FakeLauncher launcher = new FakeLauncher(client);
        CancellationSignal cancellation = new CancellationSignal();
        int[] authenticationCount = {0};
        int[] pairingCount = {0};

        NetworkTransportSelector selector = createSelector(
                false, true,
                (host, port, timeout, signal) -> false,
                mdnsWithPairingAndConnectionEndpoints(
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.95", 37128)),
                        Collections.singletonList(
                                new AdbMdnsDiscovery.Endpoint("192.168.1.95", 45683))));

        NetworkShizukuStartOperation operation = new NetworkShizukuStartOperation(
                client,
                selector,
                (candidate, signal) -> {
                    authenticationCount[0]++;
                    throw new AdbOperationException(
                            "ADB_PAIRING_REQUIRED", "Pairing required", false);
                },
                launcher,
                "127.0.0.1",
                signal -> { },
                (host, port, signal) -> {
                    pairingCount[0]++;
                    signal.cancel();
                    return false;
                });

        StartResult result = operation.execute(cancellation);

        assertEquals(StartResult.Status.CANCELLED, result.getStatus());
        assertEquals(1, authenticationCount[0]);
        assertEquals(1, pairingCount[0]);
        assertEquals(0, launcher.launchCount);
    }

    private static NetworkTransportSelector createSelector(
            boolean tcpEnabled,
            boolean wirelessAvailable,
            TcpEndpointProbe probe,
            AdbMdnsDiscovery mdns) {

        NetworkPreferences preferences = new NetworkPreferences() {
            @Override public boolean isTcpModeEnabled() { return tcpEnabled; }
            @Override public void setTcpModeEnabled(boolean enabled) { }
            @Override public int getLastAuthenticatedTcpPort() { return 37123; }
            @Override public void setLastAuthenticatedTcpPort(int port) { }
            @Override public void clearLastAuthenticatedTcpPort() { }
        };

        NetworkAvailability availability = new NetworkAvailability() {
            @Override public boolean isNetworkAvailable() {
                return wirelessAvailable;
            }
            @Override public boolean isWifiConnected() {
                return wirelessAvailable;
            }
            @Override public boolean isMulticastDiscoveryAvailable() {
                return wirelessAvailable;
            }
        };

        return new NetworkTransportSelector(preferences, availability, probe, mdns);
    }

    private static AdbMdnsDiscovery mdnsWithPairingAndConnectionEndpoints(
            List<AdbMdnsDiscovery.Endpoint> pairingEndpoints,
            List<AdbMdnsDiscovery.Endpoint> connectionEndpoints) {
        return new AdbMdnsDiscovery() {
            @Override
            public List<Endpoint> discoverPairingEndpoints(CancellationSignal signal) {
                return pairingEndpoints;
            }

            @Override
            public List<Endpoint> discoverConnectionEndpoints(CancellationSignal signal) {
                return connectionEndpoints;
            }
        };
    }

    private static AdbMdnsDiscovery mdnsWithEndpoints(
            List<AdbMdnsDiscovery.Endpoint> endpoints,
            Runnable onConnectionDiscovery) {
        return new AdbMdnsDiscovery() {
            @Override
            public List<Endpoint> discoverPairingEndpoints(CancellationSignal signal) {
                return Collections.emptyList();
            }

            @Override
            public List<Endpoint> discoverConnectionEndpoints(CancellationSignal signal) {
                onConnectionDiscovery.run();
                return endpoints;
            }
        };
    }

    private static NetworkShizukuStartOperation createOperation(
            FakeClient client,
            AdbTransportAuthenticator authenticator,
            AdbServerLauncher launcher) {

        NetworkPreferences preferences = new NetworkPreferences() {
            @Override public boolean isTcpModeEnabled() { return true; }
            @Override public void setTcpModeEnabled(boolean enabled) { }
            @Override public int getLastAuthenticatedTcpPort() { return 37123; }
            @Override public void setLastAuthenticatedTcpPort(int port) { }
            @Override public void clearLastAuthenticatedTcpPort() { }
        };

        NetworkAvailability availability = new NetworkAvailability() {
            @Override public boolean isNetworkAvailable() { return true; }
            @Override public boolean isWifiConnected() { return true; }
            @Override public boolean isMulticastDiscoveryAvailable() { return false; }
        };

        TcpEndpointProbe probe = (host, port, timeout, signal) -> true;

        AdbMdnsDiscovery mdns = new AdbMdnsDiscovery() {
            @Override
            public List<Endpoint> discoverPairingEndpoints(CancellationSignal signal) {
                return Collections.emptyList();
            }

            @Override
            public List<Endpoint> discoverConnectionEndpoints(CancellationSignal signal) {
                return Collections.emptyList();
            }
        };

        NetworkTransportSelector selector = new NetworkTransportSelector(
                preferences, availability, probe, mdns);

        return new NetworkShizukuStartOperation(
                client, selector, authenticator, launcher, "127.0.0.1");
    }

    private static final class FakeClient implements ShizukuClient {
        boolean started;
        boolean binderAlive;
        private ShizukuClient.Listener listener;

        @Override public void start() { started = true; }
        @Override public ShizukuState getState() {
            return binderAlive ? ShizukuState.BINDER_ALIVE : ShizukuState.UNAVAILABLE;
        }
        @Override public boolean isBinderAlive() { return binderAlive; }
        @Override public int checkSelfPermission() { return PackageManager.PERMISSION_DENIED; }
        @Override public int getUid() { return -1; }
        @Override public int getVersion() { return -1; }
        @Override public void requestPermission(int requestCode) { }
        @Override public boolean shouldShowRequestPermissionRationale() { return false; }

        @Override
        public void addListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public boolean removeListener(Listener listener) {
            if (this.listener == listener) {
                this.listener = null;
                return true;
            }
            return false;
        }

        int listenerCount() {
            return listener == null ? 0 : 1;
        }

        @Override public void close() { }
    }

    private static final class FakeConnection implements AuthenticatedAdbConnection {
        int closeCount;

        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream(new byte[0]);
        }
        @Override public OutputStream getOutputStream() {
            return new ByteArrayOutputStream();
        }
        @Override public int getMaxData() { return 4096; }
        @Override public void close() { closeCount++; }
    }

    private static final class FakeLauncher implements AdbServerLauncher {
        final FakeClient client;
        int launchCount;
        String lastEvent;

        FakeLauncher(FakeClient client) {
            this.client = client;
        }

        @Override
        public void launch(
                AuthenticatedAdbConnection connection,
                CancellationSignal signal) {
            launchCount++;
            lastEvent = "launch";
            client.binderAlive = true;
        }
    }
}
