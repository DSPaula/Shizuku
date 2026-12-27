package dev.dspaula.ext.runtime.start.adb;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the socket and streams after a successful ADB authentication handshake.
 */
public final class SocketAuthenticatedAdbConnection
        implements AuthenticatedAdbConnection {

    private final Socket socket;
    private final InputStream input;
    private final OutputStream output;
    private final int maxData;
    private final AtomicBoolean closed = new AtomicBoolean();

    SocketAuthenticatedAdbConnection(Socket socket, int maxData)
            throws IOException {
        this.socket = Objects.requireNonNull(socket, "socket");
        this.input = socket.getInputStream();
        this.output = socket.getOutputStream();
        if (maxData <= 0) {
            throw new IllegalArgumentException("maxData must be positive");
        }
        this.maxData = maxData;
    }

    @Override
    public InputStream getInputStream() {
        return input;
    }

    @Override
    public OutputStream getOutputStream() {
        return output;
    }

    @Override
    public int getMaxData() {
        return maxData;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Closing is best-effort and idempotent.
            }
        }
    }
}
