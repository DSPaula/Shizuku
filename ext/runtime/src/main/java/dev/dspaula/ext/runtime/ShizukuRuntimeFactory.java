package dev.dspaula.ext.runtime;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.Objects;

import dev.dspaula.ext.features.network.AndroidNetworkAvailability;
import dev.dspaula.ext.features.network.AndroidNsdMdnsDiscovery;
import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.features.network.SharedPreferencesNetworkPreferences;
import dev.dspaula.ext.features.network.SocketTcpEndpointProbe;
import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.shizuku.ShizukuClientImpl;
import dev.dspaula.ext.runtime.start.NetworkShizukuStartOperation;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;
import dev.dspaula.ext.runtime.start.AndroidWirelessDebuggingPreparer;
import dev.dspaula.ext.runtime.start.adb.AdbOperationException;
import dev.dspaula.ext.runtime.start.adb.PairingCodeProvider;
import dev.dspaula.ext.runtime.start.adb.AdbTlsIdentity;
import dev.dspaula.ext.runtime.start.adb.AdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.CompositeAdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.DefaultAdbServerLauncher;
import dev.dspaula.ext.runtime.start.adb.SocketAdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.SocketAdbWirelessTlsTransportAuthenticator;

/**
 * Creates the production runtime graph for Shizuku startup.
 *
 * The TCP host is deliberately explicit; this factory does not guess a
 * loopback address, interface address or remote endpoint.
 */
public final class ShizukuRuntimeFactory {

    private static final String NETWORK_PREFERENCES =
            SharedPreferencesNetworkPreferences.PREFERENCES_NAME;

    private ShizukuRuntimeFactory() {
        throw new AssertionError("No instances");
    }

    @NonNull
    public static ShizukuRuntime create(
            @NonNull Context context,
            @NonNull String tcpHost,
            @NonNull dev.dspaula.ext.runtime.start.adb.SharedAdbIdentity identity) {

        return create(context, tcpHost, identity, null);
    }

    @NonNull
    public static ShizukuRuntime create(
            @NonNull Context context,
            @NonNull String tcpHost,
            @NonNull dev.dspaula.ext.runtime.start.adb.SharedAdbIdentity identity,
            PairingCodeProvider pairingCodeProvider) {

        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(tcpHost, "tcpHost");
        Objects.requireNonNull(identity, "identity");

        if (tcpHost.trim().isEmpty()) {
            throw new IllegalArgumentException("tcpHost must not be empty");
        }

        Context applicationContext = context.getApplicationContext();
        if (applicationContext == null) {
            applicationContext = context;
        }

        NetworkTransportSelector transportSelector =
                    new NetworkTransportSelector(
                            new SharedPreferencesNetworkPreferences(
                                    applicationContext.getSharedPreferences(
                                            NETWORK_PREFERENCES,
                                            Context.MODE_PRIVATE)),
                            new AndroidNetworkAvailability(applicationContext),
                            new SocketTcpEndpointProbe(),
                            new AndroidNsdMdnsDiscovery(applicationContext));

        ShizukuClient shizukuClient = new ShizukuClientImpl();

        AdbTransportAuthenticator classicAuthenticator =
                new SocketAdbTransportAuthenticator(identity);

        AdbTransportAuthenticator wirelessAuthenticator;
        if (identity instanceof AdbTlsIdentity) {
            wirelessAuthenticator =
                    new SocketAdbWirelessTlsTransportAuthenticator(
                            (AdbTlsIdentity) identity);
        } else {
            wirelessAuthenticator = (candidate, signal) -> {
                throw new AdbOperationException(
                        "WIRELESS_TLS_IDENTITY_UNAVAILABLE",
                        "The configured ADB identity does not expose a Wireless TLS context.",
                        false);
            };
        }

        AdbTransportAuthenticator authenticator =
                new CompositeAdbTransportAuthenticator(
                        classicAuthenticator,
                        wirelessAuthenticator);

        ShizukuStartOperation startOperation =
                new NetworkShizukuStartOperation(
                        shizukuClient,
                        transportSelector,
                        authenticator,
                        new DefaultAdbServerLauncher(applicationContext),
                        tcpHost.trim(),
                        new AndroidWirelessDebuggingPreparer(applicationContext),
                        pairingCodeProvider);

        return new ShizukuRuntime(shizukuClient, startOperation);
    }
}
