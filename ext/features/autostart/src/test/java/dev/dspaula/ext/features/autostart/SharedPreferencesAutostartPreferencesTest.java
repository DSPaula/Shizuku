package dev.dspaula.ext.features.autostart;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SharedPreferencesAutostartPreferencesTest {

    private SharedPreferencesAutostartPreferences preferences;
    private SharedPreferences storage;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        storage = context.getSharedPreferences(
                SharedPreferencesAutostartPreferences.PREFERENCES_NAME,
                Context.MODE_PRIVATE);
        storage.edit().clear().commit();

        preferences = new SharedPreferencesAutostartPreferences(storage);
    }

    @Test
    public void defaultsToDisabledWithoutManualStop() {
        assertFalse(preferences.isAutostartEnabled());
        assertEquals(0L, preferences.getManualStopAtMillis());
    }

    @Test
    public void enablingAutostartClearsManualStopAtomically() {
        preferences.recordManualStop(123456L);

        preferences.setAutostartEnabled(true);

        assertTrue(preferences.isAutostartEnabled());
        assertEquals(0L, preferences.getManualStopAtMillis());
    }

    @Test
    public void disablingAutostartDoesNotCreateOrClearManualStop() {
        preferences.recordManualStop(123456L);

        preferences.setAutostartEnabled(false);

        assertFalse(preferences.isAutostartEnabled());
        assertEquals(123456L, preferences.getManualStopAtMillis());
    }

    @Test
    public void recordsAndClearsManualStop() {
        preferences.recordManualStop(987654L);
        assertEquals(987654L, preferences.getManualStopAtMillis());

        preferences.clearManualStop();

        assertEquals(0L, preferences.getManualStopAtMillis());
    }

    @Test
    public void rejectsNonPositiveManualStopTimestamp() {
        for (long timestamp : new long[]{0L, -1L}) {
            try {
                preferences.recordManualStop(timestamp);
                fail("Expected IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // Expected.
            }
        }
    }

    @Test
    public void persistsValuesAcrossInstances() {
        preferences.setAutostartEnabled(true);
        preferences.recordManualStop(456789L);

        SharedPreferencesAutostartPreferences restored =
                new SharedPreferencesAutostartPreferences(storage);

        assertTrue(restored.isAutostartEnabled());
        assertEquals(456789L, restored.getManualStopAtMillis());
    }
}
