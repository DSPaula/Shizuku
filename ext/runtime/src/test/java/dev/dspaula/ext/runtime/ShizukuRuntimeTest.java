package dev.dspaula.ext.runtime;

import org.junit.Test;

import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.shizuku.ShizukuState;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class ShizukuRuntimeTest {

    @Test
    public void failedCloseCanBeRetried() {
        FakeShizukuClient client = new FakeShizukuClient();
        client.failNextClose = true;
        ShizukuStartOperation operation = cancellation -> null;
        ShizukuRuntime runtime = new ShizukuRuntime(client, operation);

        try {
            runtime.close();
            fail("Expected close failure");
        } catch (IllegalStateException expected) {
            assertEquals("close failed", expected.getMessage());
        }

        assertSame(client, runtime.getShizukuClient());
        assertSame(operation, runtime.getStartOperation());
        assertEquals(1, client.closeCalls);

        runtime.close();

        assertEquals(2, client.closeCalls);
        assertAccessRejected(runtime);
    }

    @Test
    public void successfulCloseIsIdempotent() {
        FakeShizukuClient client = new FakeShizukuClient();
        ShizukuRuntime runtime = new ShizukuRuntime(
                client, cancellation -> null);

        runtime.close();
        runtime.close();

        assertEquals(1, client.closeCalls);
        assertAccessRejected(runtime);
    }

    private static void assertAccessRejected(ShizukuRuntime runtime) {
        try {
            runtime.getShizukuClient();
            fail("Expected closed runtime to reject access");
        } catch (IllegalStateException expected) {
            assertNotNull(expected.getMessage());
        }

        try {
            runtime.getStartOperation();
            fail("Expected closed runtime to reject access");
        } catch (IllegalStateException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private static final class FakeShizukuClient implements ShizukuClient {

        int closeCalls;
        boolean failNextClose;

        @Override
        public void start() {
        }

        @Override
        public ShizukuState getState() {
            return ShizukuState.UNAVAILABLE;
        }

        @Override
        public boolean isBinderAlive() {
            return false;
        }

        @Override
        public int checkSelfPermission() {
            return -1;
        }

        @Override
        public int getUid() {
            return -1;
        }

        @Override
        public int getVersion() {
            return -1;
        }

        @Override
        public void requestPermission(int requestCode) {
        }

        @Override
        public boolean shouldShowRequestPermissionRationale() {
            return false;
        }

        @Override
        public void addListener(Listener listener) {
        }

        @Override
        public boolean removeListener(Listener listener) {
            return false;
        }

        @Override
        public void close() {
            closeCalls++;
            if (failNextClose) {
                failNextClose = false;
                throw new IllegalStateException("close failed");
            }
        }
    }
}
