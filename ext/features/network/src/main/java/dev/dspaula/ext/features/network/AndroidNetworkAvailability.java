package dev.dspaula.ext.features.network;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Reads the capabilities of all networks registered with Android,
 * rather than relying only on the active network.
 * This allows a local Wi-Fi or Ethernet transport to remain detectable
 * when a VPN is also present.
 *
 * <p>Internet access and validated Internet connectivity are not required
 * for local ADB Wireless or mDNS discovery. Transport detection does not
 * guarantee multicast packet delivery. This class does not change system
 * settings.</p>
 */
public final class AndroidNetworkAvailability implements NetworkAvailability {

    private final ConnectivityManager connectivityManager;

    public AndroidNetworkAvailability(@NonNull Context context) {
        Objects.requireNonNull(context, "context");

        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }

        connectivityManager = (ConnectivityManager)
                app.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    public boolean isNetworkAvailable() {
        return hasLocalNetwork();
    }

    @Override
    public boolean isWifiConnected() {
        return hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    @Override
    public boolean isMulticastDiscoveryAvailable() {
        return hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
    }

    private boolean hasLocalNetwork() {
        return isMulticastDiscoveryAvailable();
    }

    /*
     * Keep synchronous network enumeration to avoid asynchronous callback
     * initialization and lifecycle races. Inspecting all networks also keeps
     * local Wi-Fi detection working when a VPN is active.
     */
    @SuppressWarnings("deprecation")
    private boolean hasTransport(int transport) {
        if (connectivityManager == null) {
            return false;
        }

        Network[] networks = connectivityManager.getAllNetworks();
        if (networks == null) {
            return false;
        }

        for (Network network : networks) {
            NetworkCapabilities capabilities =
                    connectivityManager.getNetworkCapabilities(network);

            if (capabilities != null
                    && capabilities.hasTransport(transport)) {
                return true;
            }
        }

        return false;
    }
}
