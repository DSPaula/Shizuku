package dev.dspaula.ext.core.feature;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

public class FeatureDescriptorTest {

    @Test
    public void shouldCreateDescriptorWithExpectedValues() {
        FeatureDescriptor descriptor = new FeatureDescriptor(
                "autostart",
                "Auto Start",
                "Starts the service automatically",
                "1.0.0"
        );

        assertEquals("autostart", descriptor.getId());
        assertEquals("Auto Start", descriptor.getName());
        assertEquals("Starts the service automatically",
                descriptor.getDescription());
        assertEquals("1.0.0", descriptor.getVersion());
    }

    @Test
    public void shouldTrimTextValues() {
        FeatureDescriptor descriptor = new FeatureDescriptor(
                " autostart ",
                " Auto Start ",
                " Automatic startup ",
                " 1.0.0 "
        );

        assertEquals("autostart", descriptor.getId());
        assertEquals("Auto Start", descriptor.getName());
        assertEquals("Automatic startup", descriptor.getDescription());
        assertEquals("1.0.0", descriptor.getVersion());
    }

    @Test
    public void shouldRejectNullValues() {
        assertThrows(NullPointerException.class,
                () -> new FeatureDescriptor(null, "Name", "Description", "1.0"));

        assertThrows(NullPointerException.class,
                () -> new FeatureDescriptor("id", null, "Description", "1.0"));

        assertThrows(NullPointerException.class,
                () -> new FeatureDescriptor("id", "Name", null, "1.0"));

        assertThrows(NullPointerException.class,
                () -> new FeatureDescriptor("id", "Name", "Description", null));
    }

    @Test
    public void shouldRejectBlankValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new FeatureDescriptor(" ", "Name", "Description", "1.0"));

        assertThrows(IllegalArgumentException.class,
                () -> new FeatureDescriptor("id", " ", "Description", "1.0"));

        assertThrows(IllegalArgumentException.class,
                () -> new FeatureDescriptor("id", "Name", "\t", "1.0"));

        assertThrows(IllegalArgumentException.class,
                () -> new FeatureDescriptor("id", "Name", "Description", ""));
    }

    @Test
    public void shouldUseIdForEquality() {
        FeatureDescriptor first = new FeatureDescriptor(
                "autostart", "Auto Start", "Description A", "1.0.0"
        );

        FeatureDescriptor second = new FeatureDescriptor(
                "autostart", "Different Name", "Description B", "2.0.0"
        );

        FeatureDescriptor third = new FeatureDescriptor(
                "watchdog", "Watchdog", "Description", "1.0.0"
        );

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, third);
    }

    @Test
    public void shouldProvideStringRepresentation() {
        FeatureDescriptor descriptor = new FeatureDescriptor(
                "autostart", "Auto Start", "Description", "1.0.0"
        );

        assertNotNull(descriptor.toString());
    }
}
