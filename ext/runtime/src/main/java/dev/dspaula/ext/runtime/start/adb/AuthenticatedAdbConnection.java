package dev.dspaula.ext.runtime.start.adb;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * An authenticated ADB transport whose socket remains open for server launch.
 */
public interface AuthenticatedAdbConnection extends AutoCloseable {

    InputStream getInputStream();

    OutputStream getOutputStream();

    int getMaxData();

    @Override
    void close();
}
