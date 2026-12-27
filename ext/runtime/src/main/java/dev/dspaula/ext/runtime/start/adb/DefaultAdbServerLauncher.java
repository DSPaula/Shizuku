package dev.dspaula.ext.runtime.start.adb;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketReader;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbStreamClient;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/** Launches the Shizuku server through an authenticated ADB shell stream. */
public final class DefaultAdbServerLauncher implements AdbServerLauncher {

    private static final int LOCAL_STREAM_ID = 1;
    private static final String SHIZUKU_LIBRARY = "libshizuku.so";

    private final Context context;

    public DefaultAdbServerLauncher(Context context) {
        this.context = Objects.requireNonNull(
                context, "context").getApplicationContext();

        if (this.context == null) {
            throw new IllegalArgumentException(
                    "Application context is unavailable");
        }
    }

    @Override
    public void launch(
            AuthenticatedAdbConnection connection,
            CancellationSignal cancellationSignal)
            throws AdbOperationException {

        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");

        if (cancellationSignal.isCanceled()) {
            throw new OperationCanceledException(
                    "ADB server launch canceled");
        }

        final String service;
        try {
            service = buildService(context.getApplicationInfo());
        } catch (IllegalArgumentException exception) {
            throw new AdbOperationException(
                    "ADB_SERVER_LAUNCH_FAILED",
                    "Unable to prepare the Shizuku server command.",
                    true,
                    exception);
        }

        final boolean[] openAttempted = {false};

        try {
            AdbStreamClient stream = new AdbStreamClient(
                    new AdbPacketReader(connection.getInputStream()),
                    new AdbPacketWriter(connection.getOutputStream()),
                    LOCAL_STREAM_ID,
                    connection.getMaxData());

            stream.execute(
                    service,
                    cancellationSignal,
                    data -> {
                        // Startup output is intentionally not retained.
                    },
                    () -> openAttempted[0] = true);

        } catch (OperationCanceledException exception) {
            throw exception;

        } catch (IOException | IllegalArgumentException exception) {
            if (cancellationSignal.isCanceled()) {
                throw new OperationCanceledException(
                        "ADB server launch canceled");
            }

            if (openAttempted[0]) {
                throw new AdbOperationException(
                        "ADB_SERVER_LAUNCH_UNCERTAIN",
                        "A_OPEN was attempted, but the server launch "
                                + "could not be confirmed. Automatic relaunch "
                                + "is blocked to prevent duplicate servers.",
                        false,
                        exception);
            }

            throw new AdbOperationException(
                    "ADB_SERVER_LAUNCH_FAILED",
                    "Unable to launch the Shizuku server through ADB.",
                    true,
                    exception);
        }
    }

    static String buildService(ApplicationInfo applicationInfo) {
        Objects.requireNonNull(applicationInfo, "applicationInfo");

        if (applicationInfo.nativeLibraryDir == null
                || applicationInfo.nativeLibraryDir.isEmpty()
                || applicationInfo.sourceDir == null
                || applicationInfo.sourceDir.isEmpty()) {
            throw new IllegalArgumentException(
                    "Application paths are unavailable");
        }

        String library = new File(
                applicationInfo.nativeLibraryDir,
                SHIZUKU_LIBRARY).getAbsolutePath();

        return "shell:" + shellQuote(library)
                + " --apk=" + shellQuote(applicationInfo.sourceDir);
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
