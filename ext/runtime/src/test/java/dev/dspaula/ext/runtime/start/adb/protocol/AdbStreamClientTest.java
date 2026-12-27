package dev.dspaula.ext.runtime.start.adb.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AdbStreamClientTest {

    private static final int LOCAL_ID = 1;
    private static final int REMOTE_ID = 7;

    @Test
    public void opensServiceConsumesOutputAndCompletesCloseHandshake() throws Exception {
        byte[] incoming = packets(
                new AdbMessage(AdbProtocol.A_OKAY, REMOTE_ID, LOCAL_ID, new byte[0]),
                new AdbMessage(AdbProtocol.A_WRTE, REMOTE_ID, LOCAL_ID, new byte[]{1, 2}),
                new AdbMessage(AdbProtocol.A_WRTE, REMOTE_ID, LOCAL_ID, new byte[]{3}),
                new AdbMessage(AdbProtocol.A_CLSE, REMOTE_ID, LOCAL_ID, new byte[0]));
        ByteArrayOutputStream outgoing = new ByteArrayOutputStream();
        List<byte[]> output = new ArrayList<>();

        client(incoming, outgoing).execute("shell:id",
                new CancellationSignal(), output::add);

        assertEquals(2, output.size());
        assertArrayEquals(new byte[]{1, 2}, output.get(0));
        assertArrayEquals(new byte[]{3}, output.get(1));

        List<AdbMessage> sent = decodePackets(outgoing.toByteArray());
        assertEquals(4, sent.size());
        assertEquals(AdbProtocol.A_OPEN, sent.get(0).getCommand());
        assertEquals(LOCAL_ID, sent.get(0).getArg0());
        assertArrayEquals("shell:id\0".getBytes(
                java.nio.charset.StandardCharsets.UTF_8), sent.get(0).getData());
        assertEquals(AdbProtocol.A_OKAY, sent.get(1).getCommand());
        assertEquals(AdbProtocol.A_OKAY, sent.get(2).getCommand());
        assertEquals(AdbProtocol.A_CLSE, sent.get(3).getCommand());
        assertEquals(REMOTE_ID, sent.get(3).getArg1());
    }

    @Test
    public void rejectsUnexpectedRemoteIdentifiers() throws Exception {
        byte[] incoming = packets(
                new AdbMessage(AdbProtocol.A_OKAY, REMOTE_ID, LOCAL_ID + 1, new byte[0]));
        AdbStreamClient stream = client(incoming, new ByteArrayOutputStream());
        assertThrows(IOException.class, () -> stream.execute(
                "shell:id", new CancellationSignal(), data -> { }));
    }

    @Test
    public void rejectsUnexpectedPacketsAfterOpening() throws Exception {
        byte[] incoming = packets(
                new AdbMessage(AdbProtocol.A_OKAY, REMOTE_ID, LOCAL_ID, new byte[0]),
                new AdbMessage(AdbProtocol.A_CNXN, 1, 4096, new byte[0]));
        AdbStreamClient stream = client(incoming, new ByteArrayOutputStream());
        assertThrows(IOException.class, () -> stream.execute(
                "shell:id", new CancellationSignal(), data -> { }));
    }

    @Test
    public void cancellationPreventsOpeningStream() {
        CancellationSignal cancellation = new CancellationSignal();
        cancellation.cancel();
        ByteArrayOutputStream outgoing = new ByteArrayOutputStream();
        AdbStreamClient stream = client(new byte[0], outgoing);
        assertThrows(OperationCanceledException.class,
                () -> stream.execute("shell:id", cancellation, data -> { }));
        assertEquals(0, outgoing.size());
    }

    private static AdbStreamClient client(byte[] incoming, ByteArrayOutputStream outgoing) {
        return new AdbStreamClient(
                new AdbPacketReader(new ByteArrayInputStream(incoming)),
                new AdbPacketWriter(outgoing), LOCAL_ID, 4096);
    }

    private static byte[] packets(AdbMessage... messages) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AdbPacketWriter writer = new AdbPacketWriter(output);
        for (AdbMessage message : messages) {
            writer.write(message);
        }
        return output.toByteArray();
    }

    private static List<AdbMessage> decodePackets(byte[] bytes) throws IOException {
        AdbPacketReader reader = new AdbPacketReader(new ByteArrayInputStream(bytes));
        List<AdbMessage> messages = new ArrayList<>();
        AdbMessage message;
        while ((message = reader.read()) != null) {
            messages.add(message);
        }
        return messages;
    }
}
