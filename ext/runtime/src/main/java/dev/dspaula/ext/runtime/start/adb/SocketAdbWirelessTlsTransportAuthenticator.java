package dev.dspaula.ext.runtime.start.adb;

import android.os.Build;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Locale;
import java.util.Objects;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbMessage;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketReader;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbProtocol;

/**
 * Implements the ADB Wireless TLS upgrade:
 * A_CNXN -> A_STLS -> TLS handshake -> A_CNXN over TLS.
 *
 * Pairing is deliberately not performed here. The persistent client certificate
 * must already have been authorized by the device's Wireless Debugging pairing flow.
 */
public final class SocketAdbWirelessTlsTransportAuthenticator
        implements AdbTransportAuthenticator {

    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int READ_TIMEOUT_MILLIS = 30_000;

    @FunctionalInterface
    interface TlsSocketFactory {
        SSLSocket create(Socket socket, String host, int port) throws IOException;
    }

    private final TlsSocketFactory tlsSocketFactory;

    public SocketAdbWirelessTlsTransportAuthenticator(
            @NonNull AdbTlsIdentity identity) {
        this(createFactory(identity));
    }

    SocketAdbWirelessTlsTransportAuthenticator(
            @NonNull TlsSocketFactory tlsSocketFactory) {
        this.tlsSocketFactory = Objects.requireNonNull(
                tlsSocketFactory, "tlsSocketFactory");
    }

    private static TlsSocketFactory createFactory(AdbTlsIdentity identity) {
        Objects.requireNonNull(identity, "identity");

        return (socket, host, port) -> {
            Socket wrapped = identity.getTlsContext()
                    .getSocketFactory()
                    .createSocket(socket, host, port, true);

            if (!(wrapped instanceof SSLSocket)) {
                throw new IOException("TLS socket factory returned a non-SSL socket");
            }
            return (SSLSocket) wrapped;
        };
    }

    @NonNull
    @Override
    public AuthenticatedAdbConnection authenticate(
            @NonNull NetworkTransportSelector.Candidate candidate,
            @NonNull CancellationSignal cancellationSignal)
            throws AdbOperationException {

        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");

        if (candidate.getTransport()
                != NetworkTransportSelector.Transport.WIRELESS_TLS) {
            throw new AdbOperationException(
                    "INVALID_ADB_TRANSPORT",
                    "The Wireless TLS authenticator received a classic TCP candidate.",
                    false);
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            throw new AdbOperationException(
                    "ADB_TLS_UNSUPPORTED",
                    "ADB Wireless TLS requires Android 11 or newer.",
                    false);
        }

        String host = candidate.getHost();
        int port = candidate.getPort();

        if (host == null || host.trim().isEmpty()
                || port < 1 || port > 65535) {
            throw new AdbOperationException(
                    "INVALID_ADB_ENDPOINT",
                    "The discovered Wireless TLS endpoint is invalid.",
                    false);
        }

        Socket socket = new Socket();
        SSLSocket tlsSocket = null;
        boolean authenticated = false;

        CancellationSignal.OnCancelListener cancelListener = () -> closeQuietly(socket);

        try {
            cancellationSignal.throwIfCanceled();
            cancellationSignal.setOnCancelListener(cancelListener);
            cancellationSignal.throwIfCanceled();

            socket.connect(
                    new InetSocketAddress(host, port),
                    CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            socket.setTcpNoDelay(true);

            AdbPacketReader plainReader =
                    new AdbPacketReader(socket.getInputStream());
            AdbPacketWriter plainWriter =
                    new AdbPacketWriter(socket.getOutputStream());

            // Initial ADB greeting. The wireless daemon answers with A_STLS.
            plainWriter.write(new AdbMessage(
                    AdbProtocol.A_CNXN,
                    AdbProtocol.A_VERSION,
                    AdbProtocol.A_MAXDATA,
                    "host::"));

            AdbMessage response = readRequired(
                    plainReader, cancellationSignal);

            if (response.getCommand() != AdbProtocol.A_STLS) {
                throw protocolFailure(
                        "The Wireless TLS endpoint did not request an A_STLS upgrade.");
            }

            // Accept the TLS upgrade before wrapping the existing TCP socket.
            plainWriter.write(new AdbMessage(
                    AdbProtocol.A_STLS,
                    AdbProtocol.A_STLS_VERSION,
                    0,
                    new byte[0]));

            tlsSocket = tlsSocketFactory.create(socket, host, port);
            tlsSocket.setSoTimeout(READ_TIMEOUT_MILLIS);
            tlsSocket.setTcpNoDelay(true);
            tlsSocket.startHandshake();

            cancellationSignal.throwIfCanceled();

            // The authenticated ADB connection banner is inside the TLS channel.
            AdbPacketReader tlsReader =
                    new AdbPacketReader(tlsSocket.getInputStream());

            response = readRequired(tlsReader, cancellationSignal);

            if (response.getCommand() != AdbProtocol.A_CNXN) {
                throw protocolFailure(
                        "The TLS channel did not return an A_CNXN response.");
            }

            if (response.getArg0() <= 0 || response.getArg1() <= 0) {
                throw protocolFailure(
                        "The TLS A_CNXN response contains invalid protocol limits.");
            }

            int maxData = Math.min(
                    response.getArg1(),
                    AdbProtocol.A_MAXDATA);

            AuthenticatedAdbConnection connection =
                    new SocketAuthenticatedAdbConnection(tlsSocket, maxData);

            authenticated = true;
            return connection;

        } catch (OperationCanceledException exception) {
            throw exception;

        } catch (SSLException exception) {
            if (cancellationSignal.isCanceled()) {
                throw new OperationCanceledException(
                        "ADB Wireless TLS authentication was cancelled.");
            }

            if (isCertificateUnknown(exception)) {
                throw new AdbOperationException(
                        "ADB_PAIRING_REQUIRED",
                        "This device has not authorized this ADB identity. "
                                + "Complete Wireless Debugging pairing once.",
                        false,
                        exception);
            }

            throw new AdbOperationException(
                    "ADB_TLS_HANDSHAKE_FAILED",
                    "The Wireless TLS handshake failed.",
                    true,
                    exception);

        } catch (AdbOperationException exception) {
            throw exception;

        } catch (IOException exception) {
            if (cancellationSignal.isCanceled()) {
                throw new OperationCanceledException(
                        "ADB Wireless TLS authentication was cancelled.");
            }

            throw new AdbOperationException(
                    "ADB_TLS_CONNECTION_FAILED",
                    "Could not establish the authenticated Wireless TLS connection.",
                    true,
                    exception);

        } finally {
            cancellationSignal.setOnCancelListener(null);

            if (!authenticated) {
                if (tlsSocket != null) {
                    closeQuietly(tlsSocket);
                } else {
                    closeQuietly(socket);
                }
            }
        }
    }

    private static AdbMessage readRequired(
            AdbPacketReader reader,
            CancellationSignal cancellationSignal) throws IOException {
        cancellationSignal.throwIfCanceled();

        AdbMessage message = reader.read();

        cancellationSignal.throwIfCanceled();

        if (message == null) {
            throw new IOException("ADB peer closed the connection during TLS negotiation");
        }
        return message;
    }

    static boolean isCertificateUnknown(Throwable throwable) {
        for (Throwable current = throwable;
             current != null;
             current = current.getCause()) {

            String message = current.getMessage();
            if (message == null) continue;

            String normalized = message.trim().toLowerCase(Locale.ROOT);
            if ("received fatal alert: certificate_unknown".equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static AdbOperationException protocolFailure(String message) {
        return new AdbOperationException(
                "ADB_TLS_PROTOCOL_ERROR",
                message,
                false);
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Preserve the original authentication result.
        }
    }
}
