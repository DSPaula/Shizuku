package dev.dspaula.ext.features.network;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android NSD implementation of ADB Wireless mDNS discovery.
 *
 * <p>Pairing and connection services are discovered independently.
 * The requested service type is used by NsdManager itself; returned
 * service-type strings are not compared literally because Android may
 * return a canonical representation with a trailing dot.</p>
 *
 * <p>Resolution is serialized to avoid losing services when Android
 * refuses concurrent resolveService requests. Resolved endpoints are
 * accepted only when their address belongs to this device and the
 * advertised port is already occupied by a local listener.</p>
 */
public final class AndroidNsdMdnsDiscovery implements AdbMdnsDiscovery {

    private static final String TAG = "ShizukuAdbMdns";

    /*
     * Shizuku-Next keeps discovery alive for a normal wireless start
     * rather than using a very short five-second window.
     */
    private static final long DISCOVERY_TIMEOUT_SECONDS = 15L;
    private static final long RESOLUTION_TIMEOUT_SECONDS = 5L;
    private static final int PORT_LISTENER_CONFIRM_TIMEOUT_MILLIS = 500;

    private final NsdManager nsdManager;
    private final WifiManager wifiManager;

    public AndroidNsdMdnsDiscovery(@NonNull Context context) {
        Objects.requireNonNull(context, "context");

        Context app = context.getApplicationContext();
        if (app == null) app = context;

        nsdManager = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        wifiManager = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
    }

    @NonNull
    @Override
    public List<Endpoint> discoverPairingEndpoints(
            @NonNull CancellationSignal cancellationSignal) {
        return discover(SERVICE_PAIRING, cancellationSignal);
    }

    @NonNull
    @Override
    public List<Endpoint> discoverConnectionEndpoints(
            @NonNull CancellationSignal cancellationSignal) {
        return discover(SERVICE_CONNECT, cancellationSignal);
    }

    private List<Endpoint> discover(
            String serviceType,
            CancellationSignal cancellationSignal) {
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        cancellationSignal.throwIfCanceled();

        /*
         * ADB Wireless debugging and its TLS mDNS services are available
         * from Android 11 (API 30).
         */
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || nsdManager == null) {
            return new ArrayList<>();
        }

        DiscoveryState state = new DiscoveryState(nsdManager);
        WifiManager.MulticastLock multicastLock = null;

        if (wifiManager != null) {
            try {
                multicastLock = wifiManager.createMulticastLock(
                        "ShizukuExt:AdbMdnsDiscovery");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            } catch (RuntimeException exception) {
                Log.w(TAG, "Could not acquire the multicast lock", exception);
                multicastLock = null;
            }
        }

        CountDownLatch discoveryFinished = new CountDownLatch(1);
        AtomicBoolean discoveryRequested = new AtomicBoolean(false);
        AtomicBoolean stopBeforeRequest = new AtomicBoolean(false);
        AtomicBoolean stopRequested = new AtomicBoolean(false);
        AtomicBoolean startFailed = new AtomicBoolean(false);

        NsdManager.DiscoveryListener listener =
                new NsdManager.DiscoveryListener() {
                    @Override
                    public void onDiscoveryStarted(String type) {
                        Log.d(TAG, "Discovery started: " + type);
                    }

                    @Override
                    public void onServiceFound(NsdServiceInfo service) {
                        /*
                         * Do not compare getServiceType() literally with
                         * SERVICE_CONNECT. Android may append a trailing
                         * dot to the canonical type. discoverServices()
                         * already scopes this listener to serviceType.
                         */
                        Log.d(TAG, "Service found: "
                                + service.getServiceName()
                                + " type=" + service.getServiceType());
                        state.serviceFound(service);
                    }

                    @Override
                    public void onServiceLost(NsdServiceInfo service) {
                        Log.d(TAG, "Service lost: " + service.getServiceName());
                    }

                    @Override
                    public void onStartDiscoveryFailed(
                            String type, int errorCode) {
                        Log.w(TAG, "Discovery start failed: "
                                + type + ", code=" + errorCode);
                        startFailed.set(true);
                        stopRequested.set(true);
                        discoveryFinished.countDown();
                    }

                    @Override
                    public void onStopDiscoveryFailed(
                            String type, int errorCode) {
                        Log.w(TAG, "Discovery stop failed: "
                                + type + ", code=" + errorCode);
                        stopRequested.set(true);
                        discoveryFinished.countDown();
                    }

                    @Override
                    public void onDiscoveryStopped(String type) {
                        Log.d(TAG, "Discovery stopped: " + type);
                        stopRequested.set(true);
                        discoveryFinished.countDown();
                    }
                };

        /*
         * stopServiceDiscovery is issued at most once. This also handles
         * cancellation racing with discoverServices(), and avoids the
         * duplicate stop request that produced NsdService's
         * "Unknown client request in STOP_DISCOVERY" message.
         */
        Runnable stopDiscovery = () -> {
            if (!discoveryRequested.get()) {
                stopBeforeRequest.set(true);
                return;
            }

            if (!stopRequested.compareAndSet(false, true)) return;

            if (startFailed.get()) {
                discoveryFinished.countDown();
                return;
            }

            try {
                nsdManager.stopServiceDiscovery(listener);
            } catch (RuntimeException exception) {
                Log.w(TAG, "Could not stop discovery: " + serviceType, exception);
                discoveryFinished.countDown();
            }
        };

        cancellationSignal.setOnCancelListener(() -> {
            stopDiscovery.run();
            discoveryFinished.countDown();
        });

        try {
            cancellationSignal.throwIfCanceled();

            try {
                nsdManager.discoverServices(
                        serviceType,
                        NsdManager.PROTOCOL_DNS_SD,
                        listener);
                discoveryRequested.set(true);
            } catch (RuntimeException exception) {
                startFailed.set(true);
                stopRequested.set(true);
                Log.w(TAG, "Could not start discovery: " + serviceType, exception);
                return state.snapshot();
            }

            if (stopBeforeRequest.get()) {
                stopDiscovery.run();
            }

            cancellationSignal.throwIfCanceled();

            discoveryFinished.await(
                    DISCOVERY_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            cancellationSignal.throwIfCanceled();

            stopDiscovery.run();

            long deadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(RESOLUTION_TIMEOUT_SECONDS);

            while (System.nanoTime() < deadline) {
                cancellationSignal.throwIfCanceled();

                if (state.hasNoPendingCallbacks()) break;

                Thread.sleep(50L);
            }

            cancellationSignal.throwIfCanceled();

            List<Endpoint> endpoints = state.snapshot();

            Log.d(TAG, "Discovery completed for "
                    + serviceType + ": " + endpoints.size() + " endpoint(s)");

            return endpoints;

        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new OperationCanceledException(
                    "mDNS discovery interrupted");
        } finally {
            state.stopAcceptingUpdates();
            cancellationSignal.setOnCancelListener(null);

            stopDiscovery.run();

            if (multicastLock != null && multicastLock.isHeld()) {
                try {
                    multicastLock.release();
                } catch (RuntimeException exception) {
                    Log.w(TAG, "Could not release the multicast lock", exception);
                }
            }
        }
    }

    /**
     * Serializes legacy resolveService requests. Android can refuse a second
     * simultaneous resolution, so newly found services wait in resolveQueue.
     */
    private static final class DiscoveryState {

        private final Object lock = new Object();
        private final NsdManager nsdManager;

        private final List<Endpoint> endpoints = new ArrayList<>();
        private final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<>();

        private NsdManager.ResolveListener pendingResolveListener;
        private boolean acceptingUpdates = true;

        DiscoveryState(NsdManager nsdManager) {
            this.nsdManager = nsdManager;
        }

        void serviceFound(NsdServiceInfo service) {
            synchronized (lock) {
                if (!acceptingUpdates) return;

                if (pendingResolveListener != null) {
                    resolveQueue.addLast(service);
                    Log.d(TAG, "Queued service resolution: "
                            + service.getServiceName()
                            + ", queued=" + resolveQueue.size());
                    return;
                }

                if (!beginResolveLocked(service)) {
                    resolveNextLocked();
                }
            }
        }

        private boolean beginResolveLocked(NsdServiceInfo service) {
            NsdManager.ResolveListener resolveListener =
                    new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(
                                NsdServiceInfo info, int errorCode) {
                            Log.w(TAG, "Resolve failed: "
                                    + info.getServiceName()
                                    + ", code=" + errorCode);
                            resolutionFinished(this, null);
                        }

                        @Override
                        public void onServiceResolved(NsdServiceInfo info) {
                            resolutionFinished(this, info);
                        }
                    };

            pendingResolveListener = resolveListener;

            try {
                nsdManager.resolveService(service, resolveListener);
                return true;
            } catch (RuntimeException exception) {
                pendingResolveListener = null;
                Log.w(TAG, "Could not resolve service: "
                        + service.getServiceName(), exception);
                return false;
            }
        }

        private void resolutionFinished(
                NsdManager.ResolveListener listener,
                NsdServiceInfo info) {
            synchronized (lock) {
                /*
                 * Ignore callbacks belonging to an older or already
                 * completed request.
                 */
                if (pendingResolveListener != listener) return;

                pendingResolveListener = null;

                if (acceptingUpdates && info != null) {
                    addEndpointLocked(info);
                }

                resolveNextLocked();
            }
        }

        private void resolveNextLocked() {
            while (acceptingUpdates
                    && pendingResolveListener == null
                    && !resolveQueue.isEmpty()) {
                NsdServiceInfo next = resolveQueue.removeFirst();
                if (beginResolveLocked(next)) return;
            }
        }

        private void addEndpointLocked(NsdServiceInfo info) {
            int port = info.getPort();

            if (port < 1 || port > 65535) {
                Log.w(TAG, "Ignoring invalid ADB port: " + port);
                return;
            }

            InetAddress address = getResolvedHost(info);

            if (address == null) {
                Log.w(TAG, "Ignoring endpoint without a resolved host");
                return;
            }

            if (!isLocalAddress(address)) {
                Log.w(TAG, "Ignoring non-local ADB endpoint: "
                        + address.getHostAddress() + ":" + port);
                return;
            }

            if (!isPortListening(address, port)) {
                Log.w(TAG, "Ignoring endpoint whose port is not listening: "
                        + address.getHostAddress() + ":" + port);
                return;
            }

            Endpoint endpoint = new Endpoint(address.getHostAddress(), port);

            if (!endpoints.contains(endpoint)) {
                endpoints.add(endpoint);
                Log.i(TAG, "Accepted local ADB endpoint: "
                        + endpoint.getHost() + ":" + endpoint.getPort());
            }
        }

        @SuppressWarnings("deprecation")
        private static InetAddress getResolvedHost(NsdServiceInfo info) {
            return info.getHost();
        }

        boolean hasNoPendingCallbacks() {
            synchronized (lock) {
                return pendingResolveListener == null && resolveQueue.isEmpty();
            }
        }

        List<Endpoint> snapshot() {
            synchronized (lock) {
                return new ArrayList<>(endpoints);
            }
        }

        void stopAcceptingUpdates() {
            synchronized (lock) {
                acceptingUpdates = false;
                resolveQueue.clear();
            }
        }
    }

    /**
     * Checks that the resolved address belongs to an interface on this device.
     * This prevents a different machine advertising the same ADB service type
     * on the local network from being treated as this device's ADB endpoint.
     */
    private static boolean isLocalAddress(InetAddress address) {
        if (address == null) return false;

        try {
            Enumeration<NetworkInterface> interfaces =
                    NetworkInterface.getNetworkInterfaces();

            if (interfaces == null) return false;

            while (interfaces.hasMoreElements()) {
                NetworkInterface networkInterface = interfaces.nextElement();
                Enumeration<InetAddress> addresses =
                        networkInterface.getInetAddresses();

                while (addresses.hasMoreElements()) {
                    if (address.equals(addresses.nextElement())) {
                        return true;
                    }
                }
            }
        } catch (SocketException | SecurityException exception) {
            Log.w(TAG, "Could not enumerate local network interfaces", exception);
        }

        return false;
    }

    /**
     * Mirrors Shizuku-Next's local-port check: binding the advertised address
     * and port succeeds only when no local listener currently occupies it.
     */
    static boolean isPortListening(InetAddress address, int port) {
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress(address, port), 1);
            return false;
        } catch (java.net.BindException bindFailure) {
            /*
             * A bind failure alone does not prove that a listener exists.
             * Confirm it with a short TCP connection before accepting the
             * endpoint as a candidate.
             */
            try (Socket confirmation = new Socket()) {
                confirmation.connect(
                        new InetSocketAddress(address, port),
                        PORT_LISTENER_CONFIRM_TIMEOUT_MILLIS);
                return true;
            } catch (java.net.ConnectException
                     | java.net.SocketTimeoutException notListening) {
                return false;
            } catch (IOException exception) {
                Log.w(TAG, "Could not confirm local ADB listener at "
                        + address.getHostAddress() + ":" + port, exception);
                return false;
            }
        } catch (IOException exception) {
            Log.w(TAG, "Unable to probe local ADB port "
                    + address.getHostAddress() + ":" + port, exception);
            return false;
        }
    }
}
