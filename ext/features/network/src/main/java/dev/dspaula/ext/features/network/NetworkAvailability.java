package dev.dspaula.ext.features.network;

/**
 * Provides the current network conditions required by Shizuku transports.
 *
 * <p>This contract observes connectivity only. It does not enable Wi-Fi,
 * change system network settings, bypass firewall rules or initiate
 * Wireless Debugging.</p>
 */
public interface NetworkAvailability {

    /**
     * Returns whether at least one registered Wi-Fi or Ethernet network is
     * available. This does not require Internet access or validated Internet
     * connectivity.
     */
    boolean isNetworkAvailable();

    /**
     * Returns whether at least one registered network uses the Wi-Fi
     * transport. Other active transports, including VPN, do not hide an
     * available Wi-Fi network.
     */
    boolean isWifiConnected();

    /**
     * Returns whether a registered Wi-Fi or Ethernet transport is available
     * as a candidate for local multicast discovery.
     *
     * <p>This reports transport availability, not guaranteed multicast
     * packet delivery. Access-point isolation, firewall rules or other
     * network restrictions may still prevent mDNS discovery. An unavailable
     * local transport must be distinguished from an empty mDNS result.</p>
     */
    boolean isMulticastDiscoveryAvailable();
}
