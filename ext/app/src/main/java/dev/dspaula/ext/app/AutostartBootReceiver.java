package dev.dspaula.ext.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

public final class AutostartBootReceiver extends BroadcastReceiver {

    interface BootHandler {
        void onBootCompleted(Context context, boolean userUnlocked);
    }

    private final BootHandler bootHandler;

    public AutostartBootReceiver() {
        this((context, userUnlocked) ->
                ExtAppComposition.getInstance(context)
                        .getAutostartController()
                        .onBootCompleted(userUnlocked));
    }

    AutostartBootReceiver(BootHandler bootHandler) {
        this.bootHandler = java.util.Objects.requireNonNull(bootHandler);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null
                || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }

        UserManager userManager =
                (UserManager) context.getSystemService(Context.USER_SERVICE);

        boolean userUnlocked =
                userManager != null && userManager.isUserUnlocked();

        bootHandler.onBootCompleted(context, userUnlocked);
    }
}
