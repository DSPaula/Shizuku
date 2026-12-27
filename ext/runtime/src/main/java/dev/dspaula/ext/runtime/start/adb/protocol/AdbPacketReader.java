package dev.dspaula.ext.runtime.start.adb.protocol;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/**
 * Reads and validates complete ADB packets from a byte stream.
 *
 * A clean EOF before a packet starts returns null. EOF in the middle
 * of a header or payload is reported as an EOFException.
 */
public final class AdbPacketReader {

    private final InputStream input;

    public AdbPacketReader(InputStream input) {
        this.input = Objects.requireNonNull(input, "input");
    }

    public AdbMessage read() throws IOException {
        byte[] header = new byte[AdbMessage.HEADER_LENGTH];

        int first = input.read();
        if (first == -1) {
            return null;
        }
        header[0] = (byte) first;

        readFully(header, 1, header.length - 1, "ADB header");

        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = buffer.getInt(0);
        int dataLength = buffer.getInt(12);
        int magic = buffer.getInt(20);

        if (magic != (command ^ 0xffffffff)) {
            throw new IOException("Invalid ADB command magic");
        }
        if (dataLength < 0 || dataLength > AdbProtocol.A_MAXDATA) {
            throw new IOException("Invalid ADB payload length: " + dataLength);
        }

        byte[] packet = new byte[AdbMessage.HEADER_LENGTH + dataLength];
        System.arraycopy(header, 0, packet, 0, header.length);

        if (dataLength > 0) {
            readFully(
                    packet,
                    AdbMessage.HEADER_LENGTH,
                    dataLength,
                    "ADB payload");
        }

        try {
            return AdbMessage.fromByteArray(packet);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid ADB packet", exception);
        }
    }

    private void readFully(
            byte[] destination,
            int offset,
            int length,
            String part) throws IOException {

        int total = 0;
        while (total < length) {
            int count = input.read(destination, offset + total, length - total);
            if (count == -1) {
                throw new EOFException(
                        "Truncated " + part + ": received " + total
                                + " of " + length + " bytes");
            }
            if (count == 0) {
                int value = input.read();
                if (value == -1) {
                    throw new EOFException(
                            "Truncated " + part + ": received " + total
                                    + " of " + length + " bytes");
                }
                destination[offset + total] = (byte) value;
                total++;
            } else {
                total += count;
            }
        }
    }
}
