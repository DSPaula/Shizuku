package dev.dspaula.ext.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import dev.dspaula.ext.features.autostart.AutostartComponentController;

import java.util.Objects;

/**
 * Applies the persisted Autostart preference to the boot receiver component.
 */
public final class AndroidAutostartComponentController
        implements AutostartComponentController {

    private final Context applicationContext;

    public AndroidAutostartComponentController(Context context) {
        applicationContext = Objects.requireNonNull(context).getApplicationContext();
    }

    @Override
    public void setEnabled(boolean enabled) {
        PackageManager packageManager = applicationContext.getPackageManager();
        ComponentName component = new ComponentName(
                applicationContext,
                AutostartBootReceiver.class
        );

        int desiredState = enabled
                ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;

        int currentState = packageManager.getComponentEnabledSetting(component);

        if (currentState == desiredState) {
            return;
        }

        packageManager.setComponentEnabledSetting(
                component,
                desiredState,
                PackageManager.DONT_KILL_APP
        );
    }
}
