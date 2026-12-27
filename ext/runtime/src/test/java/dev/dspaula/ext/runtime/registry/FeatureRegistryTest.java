package dev.dspaula.ext.runtime.registry;

import dev.dspaula.ext.core.feature.ExtFeature;
import dev.dspaula.ext.core.feature.FeatureDescriptor;
import dev.dspaula.ext.core.feature.FeatureState;

import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class FeatureRegistryTest {

    private static final class TestFeature implements ExtFeature {

        private final FeatureDescriptor descriptor;

        TestFeature(String id) {
            descriptor = new FeatureDescriptor(
                    id, id, "Test feature", "1.0.0"
            );
        }

        @Override
        public FeatureDescriptor getDescriptor() {
            return descriptor;
        }

        @Override
        public FeatureState getState() {
            return FeatureState.DISABLED;
        }
    }

    @Test
    public void shouldRegisterAndRetrieveFeature() {
        FeatureRegistry registry = new FeatureRegistry();
        TestFeature feature = new TestFeature("autostart");

        assertTrue(registry.register(feature).isSuccessful());
        assertEquals(1, registry.size());
        assertSame(feature, registry.getFeature("autostart").orElseThrow());
    }

    @Test
    public void shouldRejectDuplicateFeatureId() {
        FeatureRegistry registry = new FeatureRegistry();

        assertTrue(registry.register(new TestFeature("autostart"))
                .isSuccessful());

        var duplicateResult = registry.register(
                new TestFeature("autostart")
        );

        assertTrue(duplicateResult.isFailure());
        assertEquals(
                "FEATURE_ALREADY_REGISTERED",
                duplicateResult.getError().getCode()
        );
        assertEquals(1, registry.size());
    }

    @Test
    public void shouldAllowDifferentFeatureIds() {
        FeatureRegistry registry = new FeatureRegistry();

        assertTrue(registry.register(new TestFeature("autostart"))
                .isSuccessful());
        assertTrue(registry.register(new TestFeature("watchdog"))
                .isSuccessful());

        assertEquals(2, registry.size());
    }

    @Test
    public void shouldReturnEmptyWhenFeatureDoesNotExist() {
        FeatureRegistry registry = new FeatureRegistry();

        Optional<ExtFeature> result = registry.getFeature("missing");

        assertFalse(result.isPresent());
    }

    @Test
    public void shouldUnregisterFeature() {
        FeatureRegistry registry = new FeatureRegistry();

        registry.register(new TestFeature("autostart"));

        assertTrue(registry.unregister("autostart").isSuccessful());
        assertTrue(registry.isEmpty());
        assertTrue(registry.getFeature("autostart").isEmpty());
    }

    @Test
    public void shouldReportWhenUnregisteringUnknownFeature() {
        FeatureRegistry registry = new FeatureRegistry();

        var result = registry.unregister("missing");

        assertTrue(result.isFailure());
        assertEquals(
                "FEATURE_NOT_REGISTERED",
                result.getError().getCode()
        );
    }

    @Test
    public void shouldReturnImmutableSnapshot() {
        FeatureRegistry registry = new FeatureRegistry();
        registry.register(new TestFeature("autostart"));

        List<ExtFeature> snapshot = registry.getFeatures();

        assertEquals(1, snapshot.size());
        assertThrows(
                UnsupportedOperationException.class,
                () -> snapshot.add(new TestFeature("watchdog"))
        );

        registry.register(new TestFeature("watchdog"));

        assertEquals(1, snapshot.size());
        assertEquals(2, registry.getFeatures().size());
    }

    @Test
    public void shouldHandleConcurrentRegistrationOfSameId() throws Exception {
        FeatureRegistry registry = new FeatureRegistry();
        int threadCount = 10;

        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();

        Thread[] threads = new Thread[threadCount];

        for (int i = 0; i < threadCount; i++) {
            threads[i] = new Thread(() -> {
                ready.countDown();

                try {
                    start.await();

                    if (registry.register(new TestFeature("autostart"))
                            .isSuccessful()) {
                        successes.incrementAndGet();
                    } else {
                        failures.incrementAndGet();
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    failures.incrementAndGet();
                }
            });

            threads[i].start();
        }

        ready.await();
        start.countDown();

        for (Thread thread : threads) {
            thread.join();
        }

        assertEquals(1, successes.get());
        assertEquals(threadCount - 1, failures.get());
        assertEquals(1, registry.size());
    }
}
