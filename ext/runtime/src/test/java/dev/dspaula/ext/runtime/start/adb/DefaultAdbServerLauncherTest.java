package dev.dspaula.ext.runtime.start.adb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import android.content.pm.ApplicationInfo;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.dspaula.ext.runtime.start.adb.protocol.AdbMessage;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketReader;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbProtocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class DefaultAdbServerLauncherTest {

    @Test
    public void buildsExpectedShellService() {
        ApplicationInfo info = new ApplicationInfo();
        info.nativeLibraryDir = "/data/app/lib";
        info.sourceDir = "/data/app/base.apk";

        assertEquals(
                "shell:'/data/app/lib/libshizuku.so' --apk='/data/app/base.apk'",
                DefaultAdbServerLauncher.buildService(info));
    }

    @Test
    public void escapesSingleQuotesInPaths() {
        ApplicationInfo info = new ApplicationInfo();
        info.nativeLibraryDir = "/data/app/user's lib";
        info.sourceDir = "/data/app/user's base.apk";

        assertEquals(
                "shell:'/data/app/user'\\''s lib/libshizuku.so'"
                        + " --apk='/data/app/user'\\''s base.apk'",
                DefaultAdbServerLauncher.buildService(info));
    }

    @Test
    public void rejectsMissingApplicationPaths() {
        ApplicationInfo info = new ApplicationInfo();
        info.nativeLibraryDir = "/data/app/lib";

        assertThrows(
                IllegalArgumentException.class,
                () -> DefaultAdbServerLauncher.buildService(info));
    }

    @Test
    public void launchesThroughAuthenticatedConnectionWithoutClosingIt() throws Exception {
        byte[] incoming = packets(
                new AdbMessage(AdbProtocol.A_OKAY, 7, 1, new byte[0]),
                new AdbMessage(AdbProtocol.A_CLSE, 7, 1, new byte[0]));

        FakeConnection connection = new FakeConnection(incoming);
        ApplicationInfo applicationInfo =
                RuntimeEnvironment.getApplication().getApplicationInfo();
        applicationInfo.nativeLibraryDir = "/data/local/tmp";
        applicationInfo.sourceDir = "/data/app/base.apk";

        DefaultAdbServerLauncher launcher =
                new DefaultAdbServerLauncher(RuntimeEnvironment.getApplication());

        launcher.launch(connection, new CancellationSignal());

        assertEquals(false, connection.closed);

        AdbPacketReader reader = new AdbPacketReader(
                new ByteArrayInputStream(connection.outgoing.toByteArray()));
        AdbMessage open = reader.read();
        AdbMessage close = reader.read();

        assertEquals(AdbProtocol.A_OPEN, open.getCommand());
        assertEquals(
                "shell:" + quote("/data/local/tmp/libshizuku.so")
                        + " --apk=" + quote("/data/app/base.apk"),
                new String(open.getData(), 0, open.getData().length - 1,
                        StandardCharsets.UTF_8));
        assertEquals(AdbProtocol.A_CLSE, close.getCommand());
    }

    @Test
    public void cancellationDoesNotOpenStream() {
        FakeConnection connection = new FakeConnection(new byte[0]);
        CancellationSignal cancellation = new CancellationSignal();
        cancellation.cancel();

        DefaultAdbServerLauncher launcher =
                new DefaultAdbServerLauncher(RuntimeEnvironment.getApplication());

        assertThrows(
                OperationCanceledException.class,
                () -> launcher.launch(connection, cancellation));
        assertEquals(0, connection.outgoing.size());
        assertEquals(false, connection.closed);
    }


    @Test
    public void partialOpenWriteIsReportedAsUncertainAndNotRetryable() {
        AuthenticatedAdbConnection connection = new AuthenticatedAdbConnection() {
            @Override
            public ByteArrayInputStream getInputStream() {
                return new ByteArrayInputStream(new byte[0]);
            }

            @Override
            public OutputStream getOutputStream() {
                return new OutputStream() {
                    @Override
                    public void write(int value) throws IOException {
                        throw new IOException("Simulated socket write failure");
                    }

                    @Override
                    public void write(byte[] data, int offset, int length)
                            throws IOException {
                        // Simulate a failure after A_OPEN has been marked attempted.
                        throw new IOException("Simulated partial A_OPEN write");
                    }
                };
            }

            @Override
            public int getMaxData() {
                return AdbProtocol.A_MAXDATA;
            }

            @Override
            public void close() { }
        };

        ApplicationInfo applicationInfo =
                RuntimeEnvironment.getApplication().getApplicationInfo();
        applicationInfo.nativeLibraryDir = "/data/local/tmp";
        applicationInfo.sourceDir = "/data/app/base.apk";

        DefaultAdbServerLauncher launcher =
                new DefaultAdbServerLauncher(RuntimeEnvironment.getApplication());

        AdbOperationException exception = assertThrows(
                AdbOperationException.class,
                () -> launcher.launch(connection, new CancellationSignal()));

        assertEquals("ADB_SERVER_LAUNCH_UNCERTAIN", exception.getCode());
        assertFalse(exception.isRetryable());
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static byte[] packets(AdbMessage... messages) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AdbPacketWriter writer = new AdbPacketWriter(output);
        for (AdbMessage message : messages) {
            writer.write(message);
        }
        return output.toByteArray();
    }

    private static final class FakeConnection implements AuthenticatedAdbConnection {
        final ByteArrayOutputStream outgoing = new ByteArrayOutputStream();
        final ByteArrayInputStream incoming;
        boolean closed;

        FakeConnection(byte[] input) {
            incoming = new ByteArrayInputStream(input);
        }

        @Override
        public ByteArrayInputStream getInputStream() {
            return incoming;
        }

        @Override
        public ByteArrayOutputStream getOutputStream() {
            return outgoing;
        }

        @Override
        public int getMaxData() {
            return AdbProtocol.A_MAXDATA;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
