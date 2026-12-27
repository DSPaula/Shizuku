package dev.dspaula.ext.runtime.start.adb.protocol;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class AdbMessageTest {

    @Test
    public void encodesHeaderUsingLittleEndianOrder() {
        AdbMessage message = new AdbMessage(
                AdbProtocol.A_CNXN, 0x11223344, 0x55667788, new byte[0]);

        byte[] encoded = message.toByteArray();
        ByteBuffer header = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN);

        assertEquals(AdbProtocol.A_CNXN, header.getInt());
        assertEquals(0x11223344, header.getInt());
        assertEquals(0x55667788, header.getInt());
        assertEquals(0, header.getInt());
        assertEquals(0, header.getInt());
        assertEquals(AdbProtocol.A_CNXN ^ 0xffffffff, header.getInt());
        assertEquals(AdbMessage.HEADER_LENGTH, encoded.length);
    }

    @Test
    public void roundTripsMessageWithPayload() {
        byte[] payload = new byte[] {0, 1, 127, (byte) 0x80, (byte) 0xff};
        AdbMessage original = new AdbMessage(AdbProtocol.A_AUTH, 1, 2, payload);

        AdbMessage decoded = AdbMessage.fromByteArray(original.toByteArray());

        assertEquals(original, decoded);
        assertArrayEquals(payload, decoded.getData());
        assertTrue(decoded.isValid());
    }

    @Test
    public void checksumUsesUnsignedByteSum() {
        byte[] payload = new byte[] {1, (byte) 0x80, (byte) 0xff};

        assertEquals(1 + 128 + 255, AdbMessage.checksum(payload));
    }

    @Test
    public void stringPayloadIsUtf8AndNullTerminated() {
        AdbMessage message = new AdbMessage(AdbProtocol.A_OPEN, 1, 0, "shell:");

        assertArrayEquals(
                new byte[] {'s', 'h', 'e', 'l', 'l', ':', 0},
                message.getData());
    }

    @Test
    public void rejectsTruncatedHeader() {
        assertThrows(
                IllegalArgumentException.class,
                () -> AdbMessage.fromByteArray(new byte[AdbMessage.HEADER_LENGTH - 1]));
    }

    @Test
    public void rejectsNegativePayloadLength() {
        byte[] packet = new byte[AdbMessage.HEADER_LENGTH];
        ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(AdbProtocol.A_CNXN)
                .putInt(0)
                .putInt(0)
                .putInt(-1)
                .putInt(0)
                .putInt(AdbProtocol.A_CNXN ^ 0xffffffff);

        assertThrows(
                IllegalArgumentException.class,
                () -> AdbMessage.fromByteArray(packet));
    }

    @Test
    public void rejectsPayloadLargerThanProtocolMaximum() {
        byte[] packet = new byte[AdbMessage.HEADER_LENGTH];
        ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(AdbProtocol.A_CNXN)
                .putInt(0)
                .putInt(0)
                .putInt(AdbProtocol.A_MAXDATA + 1)
                .putInt(0)
                .putInt(AdbProtocol.A_CNXN ^ 0xffffffff);

        assertThrows(
                IllegalArgumentException.class,
                () -> AdbMessage.fromByteArray(packet));
    }

    @Test
    public void rejectsIncorrectMagic() {
        byte[] packet = new AdbMessage(
                AdbProtocol.A_CNXN, 0, 0, new byte[0]).toByteArray();
        packet[20] ^= 1;

        assertThrows(
                IllegalArgumentException.class,
                () -> AdbMessage.fromByteArray(packet));
    }

    @Test
    public void rejectsIncorrectPayloadChecksum() {
        byte[] packet = new AdbMessage(
                AdbProtocol.A_WRTE, 1, 2, new byte[] {10, 20}).toByteArray();
        packet[24] ^= 1;

        assertThrows(
                IllegalArgumentException.class,
                () -> AdbMessage.fromByteArray(packet));
    }

    @Test
    public void rejectsTrailingBytes() {
        byte[] packet = Arrays.copyOf(
                new AdbMessage(AdbProtocol.A_CNXN, 0, 0, new byte[0]).toByteArray(),
                AdbMessage.HEADER_LENGTH + 1);

        assertThrows(
                IllegalArgumentException.class,
                () -> AdbMessage.fromByteArray(packet));
    }

    @Test
    public void constructorDefensivelyCopiesPayload() {
        byte[] payload = new byte[] {1, 2, 3};
        AdbMessage message = new AdbMessage(AdbProtocol.A_WRTE, 0, 0, payload);

        payload[0] = 99;
        byte[] returned = message.getData();
        returned[1] = 99;

        assertArrayEquals(new byte[] {1, 2, 3}, message.getData());
        assertTrue(message.isValid());
    }

    @Test
    public void rejectsPayloadAboveMaximumInConstructor() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new AdbMessage(
                        AdbProtocol.A_WRTE,
                        0,
                        0,
                        new byte[AdbProtocol.A_MAXDATA + 1]));
    }
}
