package dev.dspaula.ext.core.feature;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class FeatureStateTest {

    @Test
    public void shouldExposeAllExpectedStates() {
        assertEquals(6, FeatureState.values().length);

        assertEquals(FeatureState.DISABLED, FeatureState.valueOf("DISABLED"));
        assertEquals(FeatureState.ENABLED, FeatureState.valueOf("ENABLED"));
        assertEquals(FeatureState.STARTING, FeatureState.valueOf("STARTING"));
        assertEquals(FeatureState.RUNNING, FeatureState.valueOf("RUNNING"));
        assertEquals(FeatureState.STOPPING, FeatureState.valueOf("STOPPING"));
        assertEquals(FeatureState.ERROR, FeatureState.valueOf("ERROR"));
    }
}
