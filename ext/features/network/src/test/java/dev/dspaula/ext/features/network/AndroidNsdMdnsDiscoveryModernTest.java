package dev.dspaula.ext.features.network;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.CancellationSignal;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNsdManager;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AndroidNsdMdnsDiscoveryModernTest {

    private static final String SERVICE_TYPE = "_adb-tls-connect._tcp";

    @Test
    public void android14AcceptsCanonicalServiceTypeAndUsesSequentialResolver()
            throws Exception {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        NsdManager nsdManager =
                (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        ShadowNsdManager shadow = Shadows.shadowOf(nsdManager);

        AndroidNsdMdnsDiscovery discovery =
                new AndroidNsdMdnsDiscovery(context);

        AtomicReference<List<AdbMdnsDiscovery.Endpoint>> result =
                new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch finished = new CountDownLatch(1);

        Thread worker = new Thread(() -> {
            try {
                result.set(discovery.discoverConnectionEndpoints(
                        new CancellationSignal()));
            } catch (Throwable throwable) {
                failure.set(throwable);
            } finally {
                finished.countDown();
            }
        });
        worker.start();

        NsdManager.DiscoveryListener discoveryListener =
                awaitDiscoveryListener(shadow);

        /*
         * Android may return the canonical service type with a trailing dot.
         * This must not be rejected by a literal string comparison.
         */
        NsdServiceInfo discovered = new NsdServiceInfo();
        discovered.setServiceName("adb-test");
        discovered.setServiceType(SERVICE_TYPE + ".");

        discoveryListener.onServiceFound(discovered);

        List<NsdManager.ResolveListener> callbacks =
                shadow.getResolveListeners(discovered);
        assertNotNull(callbacks);
        assertEquals(1, callbacks.size());

        InetAddress loopback = InetAddress.getByName("127.0.0.1");

        try (ServerSocket listening = new ServerSocket()) {
            listening.bind(new InetSocketAddress(loopback, 0), 1);

            NsdServiceInfo resolved = new NsdServiceInfo();
            resolved.setServiceName("adb-test");
            resolved.setServiceType(SERVICE_TYPE + ".");
            resolved.setHost(loopback);
            resolved.setPort(listening.getLocalPort());

            callbacks.get(0).onServiceResolved(resolved);

            // End the bounded discovery window without waiting 15 seconds.
            discoveryListener.onDiscoveryStopped(SERVICE_TYPE);

            assertTrue("Discovery did not finish",
                    finished.await(3, TimeUnit.SECONDS));
            worker.join(1000);

            if (failure.get() != null) {
                throw new AssertionError("Discovery failed", failure.get());
            }

            assertNotNull(result.get());
            assertEquals(1, result.get().size());
            assertEquals(
                    new AdbMdnsDiscovery.Endpoint(
                            "127.0.0.1", listening.getLocalPort()),
                    result.get().get(0));
            assertTrue("Worker thread did not finish", !worker.isAlive());
        }
    }

    private static NsdManager.DiscoveryListener awaitDiscoveryListener(
            ShadowNsdManager shadow) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);

        while (System.nanoTime() < deadline) {
            List<NsdManager.DiscoveryListener> listeners =
                    shadow.getDiscoveryListeners(SERVICE_TYPE);
            if (listeners != null && !listeners.isEmpty()) {
                return listeners.get(0);
            }
            Thread.sleep(10);
        }

        throw new AssertionError("NSD discovery listener was not registered");
    }
}
