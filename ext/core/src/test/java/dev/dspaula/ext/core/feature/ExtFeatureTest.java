package dev.dspaula.ext.core.feature;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class ExtFeatureTest {

    private static final class TestFeature implements ExtFeature {

        private final FeatureDescriptor descriptor = new FeatureDescriptor(
                "test.feature",
                "Test Feature",
                "Feature used to validate the ExtFeature contract",
                "1.0.0"
        );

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
    public void shouldExposeDescriptorAndInitialState() {
        ExtFeature feature = new TestFeature();

        assertNotNull(feature.getDescriptor());
        assertEquals("test.feature", feature.getDescriptor().getId());
        assertEquals(FeatureState.DISABLED, feature.getState());
    }
}
