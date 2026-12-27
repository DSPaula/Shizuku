package dev.dspaula.ext.runtime.start.adb;

import android.os.CancellationSignal;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;
import dev.dspaula.ext.features.network.AdbMdnsDiscovery;
import dev.dspaula.ext.features.network.NetworkAvailability;
import dev.dspaula.ext.features.network.NetworkPreferences;
import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.features.network.TcpEndpointProbe;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbMessage;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbProtocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AdbTcpModeActivatorTest {

    private static final class FakeNetworkPreferences implements NetworkPreferences {
        boolean enabled;
        int port;

        @Override
        public boolean isTcpModeEnabled() {
            return enabled;
        }

        @Override
        public void setTcpModeEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        @Override
        public int getLastAuthenticatedTcpPort() {
            return port;
        }

        @Override
        public void setLastAuthenticatedTcpPort(int port) {
            this.port = port;
        }

        @Override
        public void clearLastAuthenticatedTcpPort() {
            this.port = 0;
        }
    }

    private static final class FakeConnection implements AuthenticatedAdbConnection {
        private final ByteArrayInputStream in;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean closed;

        FakeConnection(byte[] incomingBytes) {
            this.in = new ByteArrayInputStream(incomingBytes);
        }

        @Override
        public InputStream getInputStream() {
            return in;
        }

        @Override
        public OutputStream getOutputStream() {
            return out;
        }

        @Override
        public int getMaxData() {
            return AdbProtocol.A_MAXDATA;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static byte[] buildTcpipResponse(boolean includeClose) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        AdbPacketWriter writer = new AdbPacketWriter(baos);
        writer.write(new AdbMessage(AdbProtocol.A_OKAY, 2, 1, new byte[0]));
        writer.write(new AdbMessage(
                AdbProtocol.A_WRTE,
                2,
                1,
                "restarting in TCP mode port: 5555\n".getBytes(StandardCharsets.UTF_8)));
        if (includeClose) {
            writer.write(new AdbMessage(AdbProtocol.A_CLSE, 2, 1, new byte[0]));
        }
        return baos.toByteArray();
    }

    private static NetworkTransportSelector selector(
            NetworkPreferences prefs,
            boolean wirelessAvailable,
            List<AdbMdnsDiscovery.Endpoint> endpoints,
            TcpEndpointProbe probe) {
        NetworkAvailability availability = new NetworkAvailability() {
            @Override
            public boolean isNetworkAvailable() {
                return wirelessAvailable;
            }

            @Override
            public boolean isWifiConnected() {
                return wirelessAvailable;
            }

            @Override
            public boolean isMulticastDiscoveryAvailable() {
                return wirelessAvailable;
            }
        };
        AdbMdnsDiscovery mdns = new AdbMdnsDiscovery() {
            @Override
            public List<Endpoint> discoverConnectionEndpoints(CancellationSignal signal) {
                return endpoints;
            }

            @Override
            public List<Endpoint> discoverPairingEndpoints(CancellationSignal signal) {
                return Collections.emptyList();
            }
        };
        return new NetworkTransportSelector(prefs, availability, probe, mdns);
    }

    @Test
    public void authenticatesExistingTcpListenerWithoutWireless() {
        FakeNetworkPreferences prefs = new FakeNetworkPreferences();
        TcpEndpointProbe probe = (host, port, timeoutMillis, signal) -> port == 5555;
        NetworkTransportSelector selector = selector(prefs, false, Collections.emptyList(), probe);
        AtomicInteger tcpAuths = new AtomicInteger();

        AdbTransportAuthenticator auth = (candidate, signal) -> {
            assertEquals(NetworkTransportSelector.Transport.TCP_CLASSIC, candidate.getTransport());
            tcpAuths.incrementAndGet();
            return new FakeConnection(new byte[0]);
        };

        AdbTcpModeActivator activator = new AdbTcpModeActivator(
                prefs, selector, probe, auth, signal -> { }, null, "127.0.0.1", new DiagnosticLog());

        AdbTcpModeActivator.Result result = activator.activate(5555, new CancellationSignal());
        assertTrue(result.isSuccess());
        assertTrue(result.isAlreadyListening());
        assertEquals(5555, result.getPort());
        assertEquals(1, tcpAuths.get());
        assertTrue(prefs.isTcpModeEnabled());
        assertEquals(5555, prefs.getLastAuthenticatedTcpPort());
    }

    @Test
    public void activatesTcpOverWirelessTlsAndHandlesSocketRestartClose() throws Exception {
        FakeNetworkPreferences prefs = new FakeNetworkPreferences();
        AtomicInteger probeCalls = new AtomicInteger();
        TcpEndpointProbe probe = (host, port, timeoutMillis, signal) -> {
            int call = probeCalls.incrementAndGet();
            // First check (before wireless) is false; polling check after tcpip is true.
            return call >= 2;
        };

        NetworkTransportSelector selector = selector(
                prefs,
                true,
                Collections.singletonList(new AdbMdnsDiscovery.Endpoint("127.0.0.1", 41234)),
                probe);

        byte[] truncatedTcpipStream = buildTcpipResponse(false);
        FakeConnection wirelessConn = new FakeConnection(truncatedTcpipStream);
        FakeConnection tcpConn = new FakeConnection(new byte[0]);

        AdbTransportAuthenticator auth = (candidate, signal) -> {
            if (candidate.getTransport() == NetworkTransportSelector.Transport.WIRELESS_TLS) {
                return wirelessConn;
            }
            return tcpConn;
        };

        DiagnosticLog log = new DiagnosticLog();
        AdbTcpModeActivator activator = new AdbTcpModeActivator(
                prefs, selector, probe, auth, signal -> { }, null, "127.0.0.1", log, 1_000L, 20L);

        AdbTcpModeActivator.Result result = activator.activate(5555, new CancellationSignal());
        assertTrue(result.isSuccess());
        assertFalse(result.isAlreadyListening());
        assertTrue(wirelessConn.closed);
        assertTrue(tcpConn.closed);
        assertTrue(prefs.isTcpModeEnabled());
        assertEquals(5555, prefs.getLastAuthenticatedTcpPort());
        assertTrue(log.formatAll().contains("activated and authenticated"));
    }

    @Test
    public void rejectsInvalidPortAndMissingWireless() {
        FakeNetworkPreferences prefs = new FakeNetworkPreferences();
        TcpEndpointProbe probe = (host, port, timeoutMillis, signal) -> false;
        NetworkTransportSelector selector = selector(prefs, false, Collections.emptyList(), probe);

        AdbTcpModeActivator activator = new AdbTcpModeActivator(
                prefs,
                selector,
                probe,
                (c, s) -> new FakeConnection(new byte[0]),
                signal -> { },
                null,
                "127.0.0.1",
                null,
                100L,
                20L);

        AdbTcpModeActivator.Result invalid = activator.activate(0, new CancellationSignal());
        assertFalse(invalid.isSuccess());
        assertEquals("INVALID_TCP_PORT", invalid.getErrorCode());

        AdbTcpModeActivator.Result noWifi = activator.activate(5555, new CancellationSignal());
        assertFalse(noWifi.isSuccess());
        assertEquals("WIRELESS_UNAVAILABLE", noWifi.getErrorCode());
        assertFalse(prefs.isTcpModeEnabled());
        assertEquals(0, prefs.getLastAuthenticatedTcpPort());
    }
}
