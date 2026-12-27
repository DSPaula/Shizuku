package dev.dspaula.ext.features.network;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AndroidNsdMdnsDiscoveryPortProbeTest {

    @Test
    public void occupiedLocalPortIsConfirmedAsListening() throws Exception {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");

        try (ServerSocket listener = new ServerSocket()) {
            listener.bind(new InetSocketAddress(loopback, 0), 1);

            assertTrue(AndroidNsdMdnsDiscovery.isPortListening(
                    loopback, listener.getLocalPort()));
        }
    }

    @Test
    public void freeLocalPortIsNotListening() throws Exception {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        int port;

        try (ServerSocket reservation = new ServerSocket()) {
            reservation.bind(new InetSocketAddress(loopback, 0), 1);
            port = reservation.getLocalPort();
        }

        assertFalse(AndroidNsdMdnsDiscovery.isPortListening(loopback, port));
    }
}
