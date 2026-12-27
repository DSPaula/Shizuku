package dev.dspaula.ext.features.network;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowConnectivityManager;
import org.robolectric.shadows.ShadowNetworkInfo;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AndroidNetworkAvailabilityTest {

    private ConnectivityManager connectivityManager;
    private ShadowConnectivityManager shadowConnectivityManager;
    private AndroidNetworkAvailability availability;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        connectivityManager =
                (ConnectivityManager) context.getSystemService(
                        Context.CONNECTIVITY_SERVICE);
        shadowConnectivityManager =
                org.robolectric.Shadows.shadowOf(connectivityManager);
        shadowConnectivityManager.clearAllNetworks();

        availability = new AndroidNetworkAvailability(context);
    }

    @Test
    public void wifiWithoutInternetIsAvailableForLocalDiscovery() {
        addNetwork(
                101,
                NetworkCapabilities.TRANSPORT_WIFI);

        assertTrue(availability.isNetworkAvailable());
        assertTrue(availability.isWifiConnected());
        assertTrue(availability.isMulticastDiscoveryAvailable());
    }

    @Test
    public void ethernetWithoutInternetIsAvailableForLocalDiscovery() {
        addNetwork(
                102,
                NetworkCapabilities.TRANSPORT_ETHERNET);

        assertTrue(availability.isNetworkAvailable());
        assertFalse(availability.isWifiConnected());
        assertTrue(availability.isMulticastDiscoveryAvailable());
    }

    @Test
    public void vpnDoesNotHideAvailableWifiTransport() {
        addNetwork(
                103,
                NetworkCapabilities.TRANSPORT_WIFI);
        addNetwork(
                104,
                NetworkCapabilities.TRANSPORT_VPN);

        assertTrue(availability.isNetworkAvailable());
        assertTrue(availability.isWifiConnected());
        assertTrue(availability.isMulticastDiscoveryAvailable());
    }

    @Test
    public void vpnAloneDoesNotEnableWirelessDiscovery() {
        addNetwork(
                105,
                NetworkCapabilities.TRANSPORT_VPN);

        assertFalse(availability.isNetworkAvailable());
        assertFalse(availability.isWifiConnected());
        assertFalse(availability.isMulticastDiscoveryAvailable());
    }

    private void addNetwork(int networkId, int transport) {
        Network network = org.robolectric.shadows.ShadowNetwork.newInstance(networkId);
        NetworkInfo networkInfo = ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                NetworkInfo.State.CONNECTED);

        shadowConnectivityManager.addNetwork(network, networkInfo);

        NetworkCapabilities capabilities =
                org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
        org.robolectric.Shadows.shadowOf(capabilities).addTransportType(transport);

        shadowConnectivityManager.setNetworkCapabilities(
                network,
                capabilities);
    }
}
