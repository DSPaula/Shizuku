package dev.dspaula.ext.features.network;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

/**
 * Checks whether a previously configured classic TCP endpoint is reachable.
 *
 * <p>This probe only checks endpoint availability. A successful probe does
 * not establish ADB authentication and must never be treated as an
 * authenticated connection.</p>
 *
 * <p>The implementation must use bounded connection timeouts, close its
 * sockets and promptly observe cancellation.</p>
 */
public interface TcpEndpointProbe {

    /**
     * Checks whether a TCP listener accepts connections at the given endpoint.
     *
     * @param host endpoint address
     * @param port TCP port
     * @param timeoutMillis maximum connection timeout
     * @param cancellationSignal operation cancellation signal
     * @return true when a TCP connection can be established
     */
    boolean isListenerReachable(
            @NonNull String host,
            int port,
            int timeoutMillis,
            @NonNull CancellationSignal cancellationSignal);
}
