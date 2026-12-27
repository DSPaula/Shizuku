package dev.dspaula.ext.runtime.start.adb;

import android.os.CancellationSignal;
import androidx.annotation.NonNull;

/** Platform bridge for Wireless ADB pairing. */
public interface PairingCodeProvider {
    boolean pair(
            @NonNull String host,
            int port,
            @NonNull CancellationSignal cancellationSignal
    );
}
