package dev.dspaula.ext.runtime.start.adb.protocol;

import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import java.io.IOException;
import java.util.Objects;

/** Executes one service over an authenticated ADB transport. */
public final class AdbStreamClient {

    private final AdbPacketReader reader;
    private final AdbPacketWriter writer;
    private final int localId;
    private final int maxData;

    public AdbStreamClient(
            AdbPacketReader reader,
            AdbPacketWriter writer,
            int localId,
            int maxData) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.writer = Objects.requireNonNull(writer, "writer");

        if (localId <= 0) {
            throw new IllegalArgumentException("localId must be positive");
        }
        if (maxData <= 0 || maxData > AdbProtocol.A_MAXDATA) {
            throw new IllegalArgumentException("Invalid ADB maxData: " + maxData);
        }

        this.localId = localId;
        this.maxData = maxData;
    }

    public interface OutputListener {
        void onOutput(byte[] data) throws IOException;
    }

    /** Signals the irreversible boundary immediately before attempting A_OPEN. */
    public interface OpenListener {
        void onOpenAttempted();
    }

    /** Backwards-compatible overload. */
    public void execute(
            String service,
            CancellationSignal cancellationSignal,
            OutputListener outputListener) throws IOException {
        execute(service, cancellationSignal, outputListener, () -> { });
    }

    public void execute(
            String service,
            CancellationSignal cancellationSignal,
            OutputListener outputListener,
            OpenListener openListener) throws IOException {

        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        Objects.requireNonNull(outputListener, "outputListener");
        Objects.requireNonNull(openListener, "openListener");

        if (service.isEmpty() || service.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid ADB service name");
        }

        checkCanceled(cancellationSignal);

        // A write may partially transmit and then fail. Mark uncertainty first.
        openListener.onOpenAttempted();
        writer.write(new AdbMessage(
                AdbProtocol.A_OPEN, localId, 0, service));

        int remoteId = 0;
        boolean opened = false;

        while (true) {
            checkCanceled(cancellationSignal);

            AdbMessage message = reader.read();
            if (message == null) {
                throw new IOException(
                        "ADB transport closed before stream completion");
            }

            int command = message.getCommand();

            if (command == AdbProtocol.A_OKAY) {
                if (opened || remoteId != 0
                        || message.getArg0() <= 0
                        || message.getArg1() != localId) {
                    throw new IOException("Unexpected ADB OKAY packet");
                }
                remoteId = message.getArg0();
                opened = true;
                continue;
            }

            if (command == AdbProtocol.A_WRTE) {
                if (!opened || message.getArg0() != remoteId
                        || message.getArg1() != localId) {
                    throw new IOException("Unexpected ADB WRTE packet");
                }

                byte[] data = message.getData();
                if (data.length > maxData) {
                    throw new IOException(
                            "ADB stream packet exceeds negotiated maxData");
                }

                outputListener.onOutput(data);
                writer.write(new AdbMessage(
                        AdbProtocol.A_OKAY, localId, remoteId, new byte[0]));
                continue;
            }

            if (command == AdbProtocol.A_CLSE) {
                if (message.getArg0() <= 0 || message.getArg1() != localId
                        || (opened && message.getArg0() != remoteId)) {
                    throw new IOException("Unexpected ADB CLSE packet");
                }

                writer.write(new AdbMessage(
                        AdbProtocol.A_CLSE, localId,
                        message.getArg0(), new byte[0]));
                return;
            }

            throw new IOException("Unexpected ADB stream command: 0x"
                    + Integer.toHexString(command));
        }
    }

    private static void checkCanceled(CancellationSignal signal) {
        if (signal.isCanceled()) {
            throw new OperationCanceledException(
                    "ADB stream operation canceled");
        }
    }
}
