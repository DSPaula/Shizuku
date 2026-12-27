package dev.dspaula.ext.runtime.start.adb;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.util.Objects;

import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbMessage;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketReader;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbProtocol;

/**
 * Performs the ADB classic TCP CNXN/AUTH handshake.
 *
 * Wireless TLS and A_STLS are deliberately not handled here.
 */
public final class SocketAdbTransportAuthenticator
        implements AdbTransportAuthenticator {

    private static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int DEFAULT_READ_TIMEOUT_MILLIS = 30_000;
    private static final String HOST_BANNER = "host::";

    private final SharedAdbIdentity identity;
    private final int connectTimeoutMillis;
    private final int readTimeoutMillis;

    public SocketAdbTransportAuthenticator(@NonNull SharedAdbIdentity identity) {
        this(identity,
                DEFAULT_CONNECT_TIMEOUT_MILLIS,
                DEFAULT_READ_TIMEOUT_MILLIS);
    }

    public SocketAdbTransportAuthenticator(
            @NonNull SharedAdbIdentity identity,
            int connectTimeoutMillis,
            int readTimeoutMillis) {
        this.identity = Objects.requireNonNull(identity, "identity");
        if (connectTimeoutMillis <= 0 || readTimeoutMillis <= 0) {
            throw new IllegalArgumentException("Socket timeouts must be positive");
        }
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.readTimeoutMillis = readTimeoutMillis;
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
                != NetworkTransportSelector.Transport.TCP_CLASSIC) {
            throw new AdbOperationException(
                    "WIRELESS_TLS_NOT_IMPLEMENTED",
                    "This authenticator supports classic ADB TCP only.",
                    true);
        }

        if (candidate.getHost().trim().isEmpty()
                || candidate.getPort() < 1
                || candidate.getPort() > 65535) {
            throw new AdbOperationException(
                    "INVALID_ADB_ENDPOINT",
                    "The ADB TCP endpoint is invalid.",
                    false);
        }

        Socket socket = new Socket();
        CancellationSignal.OnCancelListener cancelListener = () -> {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Cancellation must not propagate a checked socket exception.
            }
        };
        boolean authenticated = false;

        try {
            cancellationSignal.throwIfCanceled();
            cancellationSignal.setOnCancelListener(cancelListener);
            cancellationSignal.throwIfCanceled();

            socket.connect(
                    new InetSocketAddress(candidate.getHost(), candidate.getPort()),
                    connectTimeoutMillis);
            socket.setSoTimeout(readTimeoutMillis);
            socket.setTcpNoDelay(true);

            AdbPacketReader reader = new AdbPacketReader(socket.getInputStream());
            AdbPacketWriter writer = new AdbPacketWriter(socket.getOutputStream());

            writer.write(new AdbMessage(
                    AdbProtocol.A_CNXN,
                    AdbProtocol.A_VERSION,
                    AdbProtocol.A_MAXDATA,
                    HOST_BANNER));

            AdbMessage response = readRequired(reader, cancellationSignal);

            if (response.getCommand() == AdbProtocol.A_STLS) {
                throw protocolFailure(
                        "The endpoint requested A_STLS; classic TCP cannot accept a TLS upgrade.");
            }

            if (response.getCommand() == AdbProtocol.A_CNXN) {
                int maxData = validateConnection(response);
                authenticated = true;
                return new SocketAuthenticatedAdbConnection(socket, maxData);
            }

            requireAuthToken(response);

            byte[] signature;
            try {
                signature = identity.signToken(response.getData());
            } catch (GeneralSecurityException exception) {
                throw new AdbOperationException(
                        "ADB_RSA_SIGNING_FAILED",
                        "The ADB challenge could not be signed.",
                        false,
                        exception);
            }

            writer.write(new AdbMessage(
                    AdbProtocol.A_AUTH,
                    AdbProtocol.ADB_AUTH_SIGNATURE,
                    0,
                    signature));

            response = readRequired(reader, cancellationSignal);

            if (response.getCommand() == AdbProtocol.A_CNXN) {
                int maxData = validateConnection(response);
                authenticated = true;
                return new SocketAuthenticatedAdbConnection(socket, maxData);
            }

            // A second TOKEN means the signature was not accepted. Send the
            // public key so Android can display its authorization prompt.
            requireAuthToken(response);
            writer.write(new AdbMessage(
                    AdbProtocol.A_AUTH,
                    AdbProtocol.ADB_AUTH_RSAPUBLICKEY,
                    0,
                    identity.publicKeyForAuthentication()));

            response = readRequired(reader, cancellationSignal);
            if (response.getCommand() != AdbProtocol.A_CNXN) {
                if (response.getCommand() == AdbProtocol.A_STLS) {
                    throw protocolFailure(
                            "Unexpected A_STLS during classic ADB authentication.");
                }
                throw protocolFailure(
                        "The ADB peer did not confirm authentication with A_CNXN.");
            }

            int maxData = validateConnection(response);
            authenticated = true;
            return new SocketAuthenticatedAdbConnection(socket, maxData);

        } catch (android.os.OperationCanceledException exception) {
            throw new AdbOperationException(
                    "ADB_AUTHENTICATION_CANCELLED",
                    "ADB authentication was cancelled.",
                    true,
                    exception);
        } catch (AdbOperationException exception) {
            throw exception;
        } catch (IOException exception) {
            if (cancellationSignal.isCanceled()) {
                throw new AdbOperationException(
                        "ADB_AUTHENTICATION_CANCELLED",
                        "ADB authentication was cancelled.",
                        true,
                        exception);
            }
            throw new AdbOperationException(
                    "ADB_CONNECTION_FAILED",
                    "Could not establish or complete the ADB TCP connection.",
                    true,
                    exception);
        } finally {
            cancellationSignal.setOnCancelListener(null);
            if (!authenticated) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // Preserve the authentication failure.
                }
            }
        }
    }

    private static AdbMessage readRequired(
            AdbPacketReader reader,
            CancellationSignal cancellationSignal)
            throws IOException, AdbOperationException {
        cancellationSignal.throwIfCanceled();
        AdbMessage message = reader.read();
        cancellationSignal.throwIfCanceled();
        if (message == null) {
            throw new IOException("ADB peer closed the connection during handshake");
        }
        return message;
    }

    private static void requireAuthToken(AdbMessage message)
            throws AdbOperationException {
        if (message.getCommand() != AdbProtocol.A_AUTH
                || message.getArg0() != AdbProtocol.ADB_AUTH_TOKEN
                || message.getDataLength() == 0) {
            throw protocolFailure(
                    "Expected an ADB AUTH TOKEN challenge from the peer.");
        }
    }

    private static int validateConnection(AdbMessage message)
            throws AdbOperationException {
        if (message.getArg0() <= 0 || message.getArg1() <= 0) {
            throw protocolFailure("The ADB CNXN response contains invalid limits.");
        }
        return Math.min(message.getArg1(), AdbProtocol.A_MAXDATA);
    }

    private static AdbOperationException protocolFailure(String message) {
        return new AdbOperationException(
                "ADB_PROTOCOL_ERROR",
                message,
                false);
    }
}
