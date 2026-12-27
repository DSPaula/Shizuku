package dev.dspaula.ext.runtime.start.adb;

import androidx.annotation.NonNull;
import javax.net.ssl.SSLContext;

/** TLS identity backed by the same persistent key used during ADB pairing. */
public interface AdbTlsIdentity {
    @NonNull
    SSLContext getTlsContext();
}
