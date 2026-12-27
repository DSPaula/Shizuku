package dev.dspaula.ext.runtime.start.adb.protocol;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Writes complete ADB packets to a byte stream.
 *
 * Writes are synchronized so concurrent callers cannot interleave packets.
 */
public final class AdbPacketWriter {

    private final OutputStream output;

    public AdbPacketWriter(OutputStream output) {
        this.output = Objects.requireNonNull(output, "output");
    }

    public synchronized void write(AdbMessage message) throws IOException {
        Objects.requireNonNull(message, "message");

        if (!message.isValid()) {
            throw new IOException("Refusing to write an invalid ADB message");
        }

        output.write(message.toByteArray());
        output.flush();
    }
}
