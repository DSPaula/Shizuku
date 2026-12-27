package dev.dspaula.ext.runtime.start;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import dev.dspaula.ext.runtime.start.adb.AdbOperationException;

/** Prepares Android Wireless Debugging before the TLS mDNS discovery attempt. */
public interface WirelessDebuggingPreparer {

    void prepare(@NonNull CancellationSignal cancellationSignal)
            throws AdbOperationException;
}
