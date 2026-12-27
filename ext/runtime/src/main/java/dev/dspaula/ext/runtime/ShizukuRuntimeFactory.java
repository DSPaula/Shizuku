package dev.dspaula.ext.runtime;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;
import dev.dspaula.ext.features.network.AndroidNetworkAvailability;
import dev.dspaula.ext.features.network.AndroidNsdMdnsDiscovery;
import dev.dspaula.ext.features.network.NetworkPreferences;
import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.features.network.SharedPreferencesNetworkPreferences;
import dev.dspaula.ext.features.network.SocketTcpEndpointProbe;
import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.shizuku.ShizukuClientImpl;
import dev.dspaula.ext.runtime.start.AndroidWirelessDebuggingPreparer;
import dev.dspaula.ext.runtime.start.NetworkShizukuStartOperation;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;
import dev.dspaula.ext.runtime.start.adb.AdbOperationException;
import dev.dspaula.ext.runtime.start.adb.AdbTcpModeActivator;
import dev.dspaula.ext.runtime.start.adb.AdbTlsIdentity;
import dev.dspaula.ext.runtime.start.adb.AdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.CompositeAdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.DefaultAdbServerLauncher;
import dev.dspaula.ext.runtime.start.adb.PairingCodeProvider;
import dev.dspaula.ext.runtime.start.adb.SharedAdbIdentity;
import dev.dspaula.ext.runtime.start.adb.SocketAdbTransportAuthenticator;
import dev.dspaula.ext.runtime.start.adb.SocketAdbWirelessTlsTransportAuthenticator;

/**
 * Creates the production runtime graph for Shizuku startup.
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
            @NonNull SharedAdbIdentity identity) {
        return create(context, tcpHost, identity, null);
    }

    @NonNull
    public static ShizukuRuntime create(
            @NonNull Context context,
            @NonNull String tcpHost,
            @NonNull SharedAdbIdentity identity,
            @Nullable PairingCodeProvider pairingCodeProvider) {
        Context appContext = resolveAppContext(context);
        NetworkPreferences prefs = new SharedPreferencesNetworkPreferences(
                appContext.getSharedPreferences(NETWORK_PREFERENCES, Context.MODE_PRIVATE));
        return create(appContext, tcpHost, identity, pairingCodeProvider, prefs);
    }

    @NonNull
    public static ShizukuRuntime create(
            @NonNull Context context,
            @NonNull String tcpHost,
            @NonNull SharedAdbIdentity identity,
            @Nullable PairingCodeProvider pairingCodeProvider,
            @NonNull NetworkPreferences networkPreferences) {
        Context appContext = resolveAppContext(context);
        String resolvedHost = validateHost(tcpHost);
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(networkPreferences, "networkPreferences");

        NetworkTransportSelector transportSelector = new NetworkTransportSelector(
                networkPreferences,
                new AndroidNetworkAvailability(appContext),
                new SocketTcpEndpointProbe(),
                new AndroidNsdMdnsDiscovery(appContext));

        ShizukuClient shizukuClient = new ShizukuClientImpl();
        AdbTransportAuthenticator authenticator = buildAuthenticator(identity);

        ShizukuStartOperation startOperation = new NetworkShizukuStartOperation(
                shizukuClient,
                transportSelector,
                authenticator,
                new DefaultAdbServerLauncher(appContext),
                resolvedHost,
                new AndroidWirelessDebuggingPreparer(appContext),
                pairingCodeProvider);

        return new ShizukuRuntime(shizukuClient, startOperation);
    }

    @NonNull
    public static AdbTcpModeActivator createTcpModeActivator(
            @NonNull Context context,
            @NonNull String tcpHost,
            @NonNull SharedAdbIdentity identity,
            @Nullable PairingCodeProvider pairingCodeProvider,
            @NonNull NetworkPreferences networkPreferences,
            @Nullable DiagnosticLog diagnosticLog) {
        Context appContext = resolveAppContext(context);
        String resolvedHost = validateHost(tcpHost);
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(networkPreferences, "networkPreferences");

        SocketTcpEndpointProbe tcpProbe = new SocketTcpEndpointProbe();
        NetworkTransportSelector transportSelector = new NetworkTransportSelector(
                networkPreferences,
                new AndroidNetworkAvailability(appContext),
                tcpProbe,
                new AndroidNsdMdnsDiscovery(appContext));

        return new AdbTcpModeActivator(
                networkPreferences,
                transportSelector,
                tcpProbe,
                buildAuthenticator(identity),
                new AndroidWirelessDebuggingPreparer(appContext),
                pairingCodeProvider,
                resolvedHost,
                diagnosticLog);
    }

    private static Context resolveAppContext(Context context) {
        Objects.requireNonNull(context, "context");
        Context applicationContext = context.getApplicationContext();
        return applicationContext != null ? applicationContext : context;
    }

    private static String validateHost(String tcpHost) {
        Objects.requireNonNull(tcpHost, "tcpHost");
        if (tcpHost.trim().isEmpty()) {
            throw new IllegalArgumentException("tcpHost must not be empty");
        }
        return tcpHost.trim();
    }

    private static AdbTransportAuthenticator buildAuthenticator(SharedAdbIdentity identity) {
        AdbTransportAuthenticator classicAuthenticator =
                new SocketAdbTransportAuthenticator(identity);

        AdbTransportAuthenticator wirelessAuthenticator;
        if (identity instanceof AdbTlsIdentity) {
            wirelessAuthenticator =
                    new SocketAdbWirelessTlsTransportAuthenticator((AdbTlsIdentity) identity);
        } else {
            wirelessAuthenticator = (candidate, signal) -> {
                throw new AdbOperationException(
                        "WIRELESS_TLS_IDENTITY_UNAVAILABLE",
                        "The configured ADB identity does not expose a Wireless TLS context.",
                        false);
            };
        }

        return new CompositeAdbTransportAuthenticator(classicAuthenticator, wirelessAuthenticator);
    }
}
