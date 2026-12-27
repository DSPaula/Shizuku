package dev.dspaula.ext.features.network;

import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Objects;

/**
 * Socket-based implementation of TcpEndpointProbe.
 *
 * <p>A reachable listener is not considered ADB-authenticated. The caller
 * must perform the ADB authentication handshake independently.</p>
 */
public final class SocketTcpEndpointProbe implements TcpEndpointProbe {

    @Override
    public boolean isListenerReachable(
            @NonNull String host,
            int port,
            int timeoutMillis,
            @NonNull CancellationSignal cancellationSignal) {

        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");

        if (host.trim().isEmpty()) {
            throw new IllegalArgumentException("Host must not be empty");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid TCP port");
        }
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("Timeout must be positive");
        }

        cancellationSignal.throwIfCanceled();

        try (Socket socket = new Socket()) {
            cancellationSignal.setOnCancelListener(() -> {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // Closing the socket interrupts a pending connect.
                }
            });

            cancellationSignal.throwIfCanceled();

            try {
                socket.connect(
                        new InetSocketAddress(host, port),
                        timeoutMillis);
                cancellationSignal.throwIfCanceled();
                return true;
            } catch (IOException exception) {
                cancellationSignal.throwIfCanceled();
                return false;
            } finally {
                cancellationSignal.setOnCancelListener(null);
            }
        } catch (IOException exception) {
            cancellationSignal.throwIfCanceled();
            return false;
        }
    }
}
