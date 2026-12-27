package dev.dspaula.ext.features.network;

import java.util.Objects;

/**
 * Evaluates which network transports are eligible for a Shizuku start attempt.
 *
 * <p>This policy does not connect, authenticate, pair or launch the server.
 * The shared ShizukuStartOperation performs those operations.</p>
 */
public final class NetworkTransportPolicy {

    private NetworkTransportPolicy() {
        throw new AssertionError("No instances");
    }

    /**
     * TCP is eligible only when explicitly enabled and a previously
     * authenticated port is available. The caller must still verify that
     * the listener exists and authenticate the ADB connection again.
     */
    public static boolean shouldAttemptTcp(NetworkPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");

        int port = preferences.getLastAuthenticatedTcpPort();
        return preferences.isTcpModeEnabled()
                && port >= 1
                && port <= 65535;
    }

    /**
     * Wireless mDNS discovery is eligible when a local Wi-Fi or Ethernet
     * transport is available for multicast discovery.
     * A VPN transport alone is insufficient. This eligibility check does
     * not guarantee that multicast packets can be delivered.
     * Pairing and connection endpoint discovery remain separate operations.
     */
    public static boolean shouldDiscoverWireless(
            NetworkAvailability availability) {
        Objects.requireNonNull(availability, "availability");

        return availability.isNetworkAvailable()
                && availability.isMulticastDiscoveryAvailable();
    }
}
