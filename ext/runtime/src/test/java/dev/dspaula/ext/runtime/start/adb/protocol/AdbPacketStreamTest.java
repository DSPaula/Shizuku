package dev.dspaula.ext.runtime.start.adb.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import org.junit.Test;

public class AdbPacketStreamTest {

    @Test
    public void writerAndReaderRoundTrip() throws Exception {
        AdbMessage expected = new AdbMessage(
                AdbProtocol.A_WRTE, 7, 9, new byte[] {1, 2, 3, 4});
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        new AdbPacketWriter(output).write(expected);

        AdbMessage actual = new AdbPacketReader(
                new ByteArrayInputStream(output.toByteArray())).read();

        assertEquals(expected, actual);
    }

    @Test
    public void readerReturnsNullOnCleanEof() throws Exception {
        AdbPacketReader reader = new AdbPacketReader(
                new ByteArrayInputStream(new byte[0]));

        assertNull(reader.read());
    }

    @Test
    public void readerRejectsTruncatedHeader() {
        byte[] packet = new byte[AdbMessage.HEADER_LENGTH - 1];

        assertThrows(
                EOFException.class,
                () -> new AdbPacketReader(new ByteArrayInputStream(packet)).read());
    }

    @Test
    public void readerRejectsTruncatedPayload() throws Exception {
        AdbMessage message = new AdbMessage(
                AdbProtocol.A_WRTE, 1, 2, new byte[] {10, 20, 30});
        byte[] complete = message.toByteArray();
        byte[] truncated = Arrays.copyOf(complete, complete.length - 1);

        assertThrows(
                EOFException.class,
                () -> new AdbPacketReader(
                        new ByteArrayInputStream(truncated)).read());
    }

    @Test
    public void readerSupportsFragmentedInput() throws Exception {
        AdbMessage expected = new AdbMessage(
                AdbProtocol.A_CNXN, 1, 2, "host::features=shell_v2");
        byte[] packet = expected.toByteArray();

        InputStream fragmented = new ByteArrayInputStream(packet) {
            @Override
            public synchronized int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(length, 3));
            }
        };

        assertEquals(expected, new AdbPacketReader(fragmented).read());
    }

    @Test
    public void readerRejectsInvalidMagicBeforeReadingPayload() throws Exception {
        byte[] packet = new AdbMessage(
                AdbProtocol.A_WRTE, 0, 0, new byte[] {1}).toByteArray();
        packet[20] ^= 1;

        assertThrows(
                IOException.class,
                () -> new AdbPacketReader(
                        new ByteArrayInputStream(packet)).read());
    }

    @Test
    public void readerRejectsInvalidChecksum() throws Exception {
        byte[] packet = new AdbMessage(
                AdbProtocol.A_WRTE, 0, 0, new byte[] {1, 2}).toByteArray();
        packet[AdbMessage.HEADER_LENGTH] ^= 1;

        assertThrows(
                IOException.class,
                () -> new AdbPacketReader(
                        new ByteArrayInputStream(packet)).read());
    }

    @Test
    public void readerRejectsPayloadAboveMaximum() throws Exception {
        byte[] packet = new AdbMessage(
                AdbProtocol.A_WRTE, 0, 0, new byte[0]).toByteArray();

        packet[12] = (byte) (AdbProtocol.A_MAXDATA + 1);
        packet[13] = 0;
        packet[14] = 0;
        packet[15] = 0;

        assertThrows(
                IOException.class,
                () -> new AdbPacketReader(
                        new ByteArrayInputStream(packet)).read());
    }

    @Test
    public void readerCanReadConsecutivePackets() throws Exception {
        AdbMessage first = new AdbMessage(AdbProtocol.A_OKAY, 1, 2, new byte[0]);
        AdbMessage second = new AdbMessage(
                AdbProtocol.A_WRTE, 3, 4, new byte[] {5, 6});

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AdbPacketWriter writer = new AdbPacketWriter(output);
        writer.write(first);
        writer.write(second);

        AdbPacketReader reader = new AdbPacketReader(
                new ByteArrayInputStream(output.toByteArray()));

        assertEquals(first, reader.read());
        assertEquals(second, reader.read());
        assertNull(reader.read());
    }

    @Test
    public void writerProducesExactMessageBytes() throws Exception {
        AdbMessage message = new AdbMessage(
                AdbProtocol.A_AUTH,
                AdbProtocol.ADB_AUTH_TOKEN,
                0,
                new byte[] {11, 12, 13});
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        new AdbPacketWriter(output).write(message);

        assertArrayEquals(message.toByteArray(), output.toByteArray());
        assertTrue(output.size() > AdbMessage.HEADER_LENGTH);
    }
}
