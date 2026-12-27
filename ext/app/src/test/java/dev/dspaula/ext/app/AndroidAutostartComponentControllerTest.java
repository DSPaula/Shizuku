package dev.dspaula.ext.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AndroidAutostartComponentControllerTest {

    private Context context;
    private PackageManager packageManager;
    private ComponentName receiver;
    private AndroidAutostartComponentController controller;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        packageManager = context.getPackageManager();
        receiver = new ComponentName(context, AutostartBootReceiver.class);
        controller = new AndroidAutostartComponentController(context);
    }

    @Test
    public void enablingAutostartEnablesBootReceiver() {
        controller.setEnabled(true);

        assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                packageManager.getComponentEnabledSetting(receiver)
        );
    }

    @Test
    public void disablingAutostartDisablesBootReceiver() {
        controller.setEnabled(true);
        controller.setEnabled(false);

        assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                packageManager.getComponentEnabledSetting(receiver)
        );
    }

    @Test
    public void reconciliationCanRestorePersistedEnabledState() {
        controller.setEnabled(false);

        AndroidAutostartComponentController recreatedController =
                new AndroidAutostartComponentController(context);

        recreatedController.setEnabled(true);

        assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                packageManager.getComponentEnabledSetting(receiver)
        );
    }

    @Test
    public void repeatedEnableAndDisableCallsRemainConsistent() {
        controller.setEnabled(true);
        controller.setEnabled(true);

        assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                packageManager.getComponentEnabledSetting(receiver)
        );

        controller.setEnabled(false);
        controller.setEnabled(false);

        assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                packageManager.getComponentEnabledSetting(receiver)
        );
    }
}
