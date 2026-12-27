package dev.dspaula.ext.runtime.start.adb.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Immutable ADB protocol message.
 *
 * Wire header: command, arg0, arg1, data length, data checksum and magic.
 * All header integers are encoded in little-endian order.
 */
public final class AdbMessage {

    public static final int HEADER_LENGTH = 24;

    private final int command;
    private final int arg0;
    private final int arg1;
    private final byte[] data;
    private final int dataChecksum;

    public AdbMessage(int command, int arg0, int arg1, byte[] data) {
        byte[] payload = data == null ? new byte[0] : data.clone();
        if (payload.length > AdbProtocol.A_MAXDATA) {
            throw new IllegalArgumentException("ADB payload exceeds maximum size");
        }

        this.command = command;
        this.arg0 = arg0;
        this.arg1 = arg1;
        this.data = payload;
        this.dataChecksum = checksum(payload);
    }

    public AdbMessage(int command, int arg0, int arg1, String data) {
        this(command, arg0, arg1, encodeString(data));
    }

    private static byte[] encodeString(String value) {
        if (value == null) {
            throw new IllegalArgumentException("data must not be null");
        }
        byte[] content = value.getBytes(StandardCharsets.UTF_8);
        byte[] result = Arrays.copyOf(content, content.length + 1);
        result[result.length - 1] = 0;
        return result;
    }

    /**
     * ADB's legacy checksum is the sum of unsigned payload bytes,
     * not the standard CRC-32 algorithm.
     */
    public static int checksum(byte[] data) {
        if (data == null) {
            return 0;
        }

        int result = 0;
        for (byte value : data) {
            result += value & 0xff;
        }
        return result;
    }

    public int getCommand() {
        return command;
    }

    public int getArg0() {
        return arg0;
    }

    public int getArg1() {
        return arg1;
    }

    public int getDataLength() {
        return data.length;
    }

    public int getDataChecksum() {
        return dataChecksum;
    }

    public int getMagic() {
        return command ^ 0xffffffff;
    }

    public byte[] getData() {
        return data.clone();
    }

    /**
     * Checks the message's internal length, checksum and magic values.
     */
    public boolean isValid() {
        return data.length <= AdbProtocol.A_MAXDATA
                && dataChecksum == checksum(data)
                && getMagic() == (command ^ 0xffffffff);
    }

    public byte[] toByteArray() {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_LENGTH + data.length)
                .order(ByteOrder.LITTLE_ENDIAN);

        buffer.putInt(command);
        buffer.putInt(arg0);
        buffer.putInt(arg1);
        buffer.putInt(data.length);
        buffer.putInt(dataChecksum);
        buffer.putInt(getMagic());
        buffer.put(data);

        return buffer.array();
    }

    /**
     * Decodes and validates one complete ADB packet.
     *
     * Trailing bytes and truncated payloads are rejected. The caller is
     * responsible for framing packets when reading from a stream.
     */
    public static AdbMessage fromByteArray(byte[] packet) {
        if (packet == null || packet.length < HEADER_LENGTH) {
            throw new IllegalArgumentException("Truncated ADB header");
        }

        ByteBuffer buffer = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);

        int command = buffer.getInt();
        int arg0 = buffer.getInt();
        int arg1 = buffer.getInt();
        int dataLength = buffer.getInt();
        int expectedChecksum = buffer.getInt();
        int magic = buffer.getInt();

        if (dataLength < 0 || dataLength > AdbProtocol.A_MAXDATA) {
            throw new IllegalArgumentException("Invalid ADB payload length: " + dataLength);
        }

        if (packet.length != HEADER_LENGTH + dataLength) {
            throw new IllegalArgumentException("ADB packet length does not match header");
        }

        if (magic != (command ^ 0xffffffff)) {
            throw new IllegalArgumentException("Invalid ADB command magic");
        }

        byte[] payload = new byte[dataLength];
        buffer.get(payload);

        if (expectedChecksum != checksum(payload)) {
            throw new IllegalArgumentException("Invalid ADB payload checksum");
        }

        return new AdbMessage(command, arg0, arg1, payload);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AdbMessage)) {
            return false;
        }

        AdbMessage that = (AdbMessage) other;
        return command == that.command
                && arg0 == that.arg0
                && arg1 == that.arg1
                && Arrays.equals(data, that.data);
    }

    @Override
    public int hashCode() {
        int result = command;
        result = 31 * result + arg0;
        result = 31 * result + arg1;
        result = 31 * result + Arrays.hashCode(data);
        return result;
    }

    @Override
    public String toString() {
        return "AdbMessage{command=0x"
                + Integer.toHexString(command)
                + ", arg0=" + arg0
                + ", arg1=" + arg1
                + ", dataLength=" + data.length
                + '}';
    }
}
