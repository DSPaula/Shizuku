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
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AndroidNsdMdnsDiscoveryLegacyTest {

    @Test
    public void legacyResolutionsAreSerializedAndQueueContinues() throws Exception {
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

        NsdServiceInfo first = service("adb-first", false);
        NsdServiceInfo second = service("adb-second", true);

        discoveryListener.onServiceFound(first);
        discoveryListener.onServiceFound(second);

        List<NsdManager.ResolveListener> firstListeners =
                shadow.getResolveListeners(first);
        assertNotNull(firstListeners);
        assertEquals(1, firstListeners.size());

        /*
         * Only the first service may be resolving. The second one must
         * remain queued until the first callback finishes.
         */
        List<NsdManager.ResolveListener> secondBefore =
                shadow.getResolveListeners(second);
        assertTrue(secondBefore == null || secondBefore.isEmpty());

        InetAddress loopback = InetAddress.getByName("127.0.0.1");

        try (ServerSocket firstListening = new ServerSocket();
             ServerSocket secondListening = new ServerSocket()) {
            firstListening.bind(new InetSocketAddress(loopback, 0), 1);
            secondListening.bind(new InetSocketAddress(loopback, 0), 1);

            NsdManager.ResolveListener firstListener = firstListeners.get(0);

            NsdServiceInfo firstResolved = service("adb-first", false);
            firstResolved.setHost(loopback);
            firstResolved.setPort(firstListening.getLocalPort());

            firstListener.onServiceResolved(firstResolved);

            List<NsdManager.ResolveListener> secondListeners =
                    awaitResolveListener(shadow, second);
            assertNotNull(secondListeners);
            assertEquals(1, secondListeners.size());

            NsdManager.ResolveListener secondListener = secondListeners.get(0);
            assertNotSame(firstListener, secondListener);

            NsdServiceInfo secondResolved = service("adb-second", true);
            secondResolved.setHost(loopback);
            secondResolved.setPort(secondListening.getLocalPort());

            secondListener.onServiceResolved(secondResolved);

            discoveryListener.onDiscoveryStopped(
                    AdbMdnsDiscovery.SERVICE_CONNECT);

            assertTrue("Discovery did not finish",
                    finished.await(3, TimeUnit.SECONDS));
            worker.join(1000);

            if (failure.get() != null) {
                throw new AssertionError("Discovery failed", failure.get());
            }

            assertNotNull(result.get());
            assertEquals(2, result.get().size());
            assertTrue(result.get().contains(
                    new AdbMdnsDiscovery.Endpoint(
                            "127.0.0.1", firstListening.getLocalPort())));
            assertTrue(result.get().contains(
                    new AdbMdnsDiscovery.Endpoint(
                            "127.0.0.1", secondListening.getLocalPort())));
            assertTrue("Worker thread did not finish", !worker.isAlive());
        }
    }

    private static NsdServiceInfo service(String name, boolean canonicalType) {
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(name);
        info.setServiceType(
                canonicalType
                        ? AdbMdnsDiscovery.SERVICE_CONNECT + "."
                        : AdbMdnsDiscovery.SERVICE_CONNECT);
        return info;
    }

    private static NsdManager.DiscoveryListener awaitDiscoveryListener(
            ShadowNsdManager shadow) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);

        while (System.nanoTime() < deadline) {
            List<NsdManager.DiscoveryListener> listeners =
                    shadow.getDiscoveryListeners(
                            AdbMdnsDiscovery.SERVICE_CONNECT);
            if (listeners != null && !listeners.isEmpty()) {
                return listeners.get(0);
            }
            Thread.sleep(10);
        }

        throw new AssertionError("NSD discovery listener was not registered");
    }

    private static List<NsdManager.ResolveListener> awaitResolveListener(
            ShadowNsdManager shadow,
            NsdServiceInfo service) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);

        while (System.nanoTime() < deadline) {
            List<NsdManager.ResolveListener> listeners =
                    shadow.getResolveListeners(service);
            if (listeners != null && !listeners.isEmpty()) {
                return listeners;
            }
            Thread.sleep(10);
        }

        throw new AssertionError(
                "Queued NSD service was not resolved: " + service.getServiceName());
    }
}
