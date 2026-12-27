package dev.dspaula.ext.runtime.start;

import android.os.CancellationSignal;

import dev.dspaula.ext.runtime.start.adb.AdbOperationException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AndroidWirelessDebuggingPreparerTest {

    @Test
    public void alreadyEnabledDoesNotRequireSecureSettingsPermission() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.value = 1;
        settings.permission = false;

        new AndroidWirelessDebuggingPreparer(settings)
                .prepare(new CancellationSignal());

        assertEquals(0, settings.writeCount);
    }

    @Test
    public void disabledSettingWithoutPermissionReturnsSpecificFailure() {
        FakeSettings settings = new FakeSettings();
        settings.value = 0;
        settings.permission = false;

        AdbOperationException error = assertThrows(
                AdbOperationException.class,
                () -> new AndroidWirelessDebuggingPreparer(settings)
                        .prepare(new CancellationSignal()));

        assertEquals("WRITE_SECURE_SETTINGS_REQUIRED", error.getCode());
        assertEquals(0, settings.writeCount);
    }

    @Test
    public void writesAndVerifiesWirelessDebuggingWhenPermissionExists() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.value = 0;
        settings.permission = true;

        new AndroidWirelessDebuggingPreparer(settings)
                .prepare(new CancellationSignal());

        assertEquals(1, settings.writeCount);
        assertEquals(1, settings.value);
    }

    @Test
    public void reportsWhenAndroidDoesNotKeepTheSettingEnabled() {
        FakeSettings settings = new FakeSettings();
        settings.value = 0;
        settings.permission = true;
        settings.writeResult = true;
        settings.changeValueOnWrite = false;

        AdbOperationException error = assertThrows(
                AdbOperationException.class,
                () -> new AndroidWirelessDebuggingPreparer(settings)
                        .prepare(new CancellationSignal()));

        assertEquals("ADB_WIFI_ENABLE_REJECTED", error.getCode());
    }

    private static final class FakeSettings
            implements AndroidWirelessDebuggingPreparer.SettingsAccess {

        int value;
        int writeCount;
        boolean permission;
        boolean writeResult = true;
        boolean changeValueOnWrite = true;

        @Override public int readValue() { return value; }
        @Override public boolean canWrite() { return permission; }
        @Override public boolean readbackReliable() { return true; }

        @Override
        public boolean writeEnabled() {
            writeCount++;
            if (writeResult && changeValueOnWrite) value = 1;
            return writeResult;
        }
    }
}
