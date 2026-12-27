package dev.dspaula.ext.features.network;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class TcpAuthenticationRecorderTest {

    @Test
    public void authenticationSuccessPersistsAuthenticatedPort() {
        FakeNetworkPreferences preferences = new FakeNetworkPreferences();
        TcpAuthenticationRecorder recorder =
                new TcpAuthenticationRecorder(preferences);

        recorder.onAuthenticationSucceeded(37123);

        assertEquals(37123, preferences.lastAuthenticatedPort);
        assertEquals(1, preferences.writeCount);
    }

    @Test
    public void invalidPortIsRejectedWithoutPersistence() {
        FakeNetworkPreferences preferences = new FakeNetworkPreferences();
        TcpAuthenticationRecorder recorder =
                new TcpAuthenticationRecorder(preferences);

        assertThrows(
                IllegalArgumentException.class,
                () -> recorder.onAuthenticationSucceeded(0)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> recorder.onAuthenticationSucceeded(65536)
        );

        assertEquals(-1, preferences.lastAuthenticatedPort);
        assertEquals(0, preferences.writeCount);
    }

    private static final class FakeNetworkPreferences
            implements NetworkPreferences {

        int lastAuthenticatedPort = -1;
        int writeCount;

        @Override
        public boolean isTcpModeEnabled() {
            return false;
        }

        @Override
        public void setTcpModeEnabled(boolean enabled) {
        }

        @Override
        public int getLastAuthenticatedTcpPort() {
            return lastAuthenticatedPort;
        }

        @Override
        public void setLastAuthenticatedTcpPort(int port) {
            lastAuthenticatedPort = port;
            writeCount++;
        }

        @Override
        public void clearLastAuthenticatedTcpPort() {
            lastAuthenticatedPort = -1;
        }
    }
}
