package dev.dspaula.ext.runtime.shizuku;

import android.content.pm.PackageManager;
import android.os.RemoteException;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import dev.dspaula.ext.runtime.shizuku.internal.ShizukuApi;
import rikka.shizuku.Shizuku;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ShizukuClientImplTest {

    @Test
    public void startResolvesGrantedPermissionAndNotifiesStateChange() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.permission = PackageManager.PERMISSION_GRANTED;

        ShizukuClientImpl client = new ShizukuClientImpl(api);
        AtomicInteger notifications = new AtomicInteger();

        client.addListener(new RecordingListener() {
            @Override
            public void onStateChanged(ShizukuState state) {
                assertEquals(ShizukuState.READY, state);
                notifications.incrementAndGet();
            }
        });

        client.start();

        assertEquals(ShizukuState.READY, client.getState());
        assertEquals(1, notifications.get());

        client.start();
        assertEquals(1, notifications.get());
    }

    @Test
    public void binderDeathAndRecoveryUpdateState() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.permission = PackageManager.PERMISSION_GRANTED;

        ShizukuClientImpl client = new ShizukuClientImpl(api);
        client.start();
        assertEquals(ShizukuState.READY, client.getState());

        api.alive = false;
        api.fireBinderDead();
        assertEquals(ShizukuState.UNAVAILABLE, client.getState());

        api.replaceBinder();
        api.alive = true;
        api.fireBinderReceived();
        assertEquals(ShizukuState.READY, client.getState());
    }

    @Test
    public void replacedBinderDuringPermissionCheckDoesNotPublishStaleState() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.permission = PackageManager.PERMISSION_DENIED;

        ShizukuClientImpl client = new ShizukuClientImpl(api);
        client.start();
        assertEquals(ShizukuState.PERMISSION_DENIED, client.getState());

        api.permission = PackageManager.PERMISSION_GRANTED;
        api.onPermissionCheck = api::replaceBinder;
        api.fireBinderReceived();

        assertEquals(ShizukuState.PERMISSION_DENIED, client.getState());

        api.onPermissionCheck = null;
        api.fireBinderReceived();
        assertEquals(ShizukuState.READY, client.getState());
    }

    @Test
    public void remoteExceptionIsClassifiedAsBinderAliveWhenBinderRemainsAlive() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.permissionFailure = new IllegalStateException(
                "Remote call failed", new RemoteException("Binder transaction failed"));

        ShizukuClientImpl client = new ShizukuClientImpl(api);
        client.start();

        assertEquals(ShizukuState.BINDER_ALIVE, client.getState());
    }

    @Test
    public void unrelatedRuntimeExceptionIsNotSwallowed() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.permissionFailure = new IllegalArgumentException("Programming error");

        ShizukuClientImpl client = new ShizukuClientImpl(api);

        assertThrows(IllegalArgumentException.class, client::start);
    }

    @Test
    public void closeRemovesCallbacksAndPreventsFurtherNotifications() {
        FakeShizukuApi api = new FakeShizukuApi();
        ShizukuClientImpl client = new ShizukuClientImpl(api);
        AtomicInteger notifications = new AtomicInteger();

        client.addListener(new RecordingListener() {
            @Override
            public void onStateChanged(ShizukuState state) {
                notifications.incrementAndGet();
            }
        });

        client.start();
        assertEquals(1, notifications.get());

        client.close();
        client.close();

        assertEquals(1, api.removedBinderReceived);
        assertEquals(1, api.removedBinderDead);
        assertEquals(1, api.removedPermissionResult);

        api.fireBinderReceived();
        api.fireBinderDead();
        api.firePermissionResult(7, PackageManager.PERMISSION_GRANTED);

        assertEquals(1, notifications.get());
        assertEquals(ShizukuState.UNAVAILABLE, client.getState());
        assertThrows(IllegalStateException.class, client::start);
        assertThrows(IllegalStateException.class,
                () -> client.addListener(new RecordingListener() {}));
    }

    @Test
    public void startRollsBackOnlySuccessfullyRegisteredCallbacksAndCanRetry() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.failAddPermissionResultOnce = true;

        ShizukuClientImpl client = new ShizukuClientImpl(api);

        assertThrows(IllegalStateException.class, client::start);

        assertEquals(1, api.addedBinderDead);
        assertEquals(1, api.addedPermissionResult);
        assertEquals(0, api.addedBinderReceived);

        assertEquals(1, api.removeAttemptsBinderDead);
        assertEquals(0, api.removeAttemptsPermissionResult);
        assertEquals(0, api.removeAttemptsBinderReceived);

        client.start();

        assertEquals(2, api.addedBinderDead);
        assertEquals(2, api.addedPermissionResult);
        assertEquals(1, api.addedBinderReceived);
        assertEquals(ShizukuState.PERMISSION_DENIED, client.getState());

        client.close();
    }

    @Test
    public void closeAttemptsAllRemovalsAndRetriesOnlyFailedRemoval() {
        FakeShizukuApi api = new FakeShizukuApi();
        ShizukuClientImpl client = new ShizukuClientImpl(api);
        client.start();

        api.failRemoveBinderReceivedOnce = true;

        assertThrows(IllegalStateException.class, client::close);

        assertEquals(1, api.removeAttemptsBinderReceived);
        assertEquals(1, api.removeAttemptsBinderDead);
        assertEquals(1, api.removeAttemptsPermissionResult);

        assertEquals(1, api.removedBinderDead);
        assertEquals(1, api.removedPermissionResult);
        assertEquals(0, api.removedBinderReceived);
        assertEquals(ShizukuState.UNAVAILABLE, client.getState());

        client.close();
        client.close();

        assertEquals(2, api.removeAttemptsBinderReceived);
        assertEquals(1, api.removeAttemptsBinderDead);
        assertEquals(1, api.removeAttemptsPermissionResult);
        assertEquals(1, api.removedBinderReceived);
    }

    @Test
    public void closeWithoutStartDoesNotRemoveUnregisteredCallbacks() {
        FakeShizukuApi api = new FakeShizukuApi();
        ShizukuClientImpl client = new ShizukuClientImpl(api);

        client.close();
        client.close();

        assertEquals(0, api.removeAttemptsBinderReceived);
        assertEquals(0, api.removeAttemptsBinderDead);
        assertEquals(0, api.removeAttemptsPermissionResult);
    }

    @Test
    public void listenerAddedAfterStartReceivesOnlyFutureChanges() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.alive = false;
        ShizukuClientImpl client = new ShizukuClientImpl(api);
        client.start();

        AtomicInteger notifications = new AtomicInteger();
        RecordingListener listener = new RecordingListener() {
            @Override
            public void onStateChanged(ShizukuState state) {
                notifications.incrementAndGet();
            }
        };

        client.addListener(listener);
        assertEquals(0, notifications.get());
        assertEquals(ShizukuState.UNAVAILABLE, client.getState());

        api.replaceBinder();
        api.alive = true;
        api.fireBinderReceived();

        assertEquals(1, notifications.get());
        assertTrue(client.removeListener(listener));
        assertFalse(client.removeListener(listener));
    }

    @Test
    public void listenerFailureDoesNotPreventOtherListeners() {
        FakeShizukuApi api = new FakeShizukuApi();
        ShizukuClientImpl client = new ShizukuClientImpl(api);
        AtomicInteger notifications = new AtomicInteger();

        client.addListener(new RecordingListener() {
            @Override
            public void onStateChanged(ShizukuState state) {
                throw new IllegalStateException("Listener failure");
            }
        });
        client.addListener(new RecordingListener() {
            @Override
            public void onStateChanged(ShizukuState state) {
                notifications.incrementAndGet();
            }
        });

        client.start();

        assertEquals(1, notifications.get());
    }

    @Test
    public void permissionResultIsForwarded() {
        FakeShizukuApi api = new FakeShizukuApi();
        ShizukuClientImpl client = new ShizukuClientImpl(api);
        AtomicInteger requestCode = new AtomicInteger(-1);
        AtomicInteger grantResult = new AtomicInteger(-1);

        client.addListener(new RecordingListener() {
            @Override
            public void onPermissionResult(int request, int result) {
                requestCode.set(request);
                grantResult.set(result);
            }
        });

        client.start();
        api.firePermissionResult(42, PackageManager.PERMISSION_GRANTED);

        assertEquals(42, requestCode.get());
        assertEquals(PackageManager.PERMISSION_GRANTED, grantResult.get());
    }

    @Test
    public void publicOperationsDelegateToShizukuApi() {
        FakeShizukuApi api = new FakeShizukuApi();
        api.uid = 2000;
        api.version = 13;
        api.rationale = true;

        ShizukuClientImpl client = new ShizukuClientImpl(api);

        assertTrue(client.isBinderAlive());
        assertEquals(PackageManager.PERMISSION_DENIED, client.checkSelfPermission());
        assertEquals(2000, client.getUid());
        assertEquals(13, client.getVersion());
        assertTrue(client.shouldShowRequestPermissionRationale());

        client.requestPermission(91);
        assertEquals(91, api.requestedCode);
    }

    private abstract static class RecordingListener implements ShizukuClient.Listener {
        @Override
        public void onStateChanged(ShizukuState state) {
        }

        @Override
        public void onPermissionResult(int requestCode, int grantResult) {
        }
    }

    private static final class FakeShizukuApi implements ShizukuApi {

        private Object binderToken = new Object();
        private boolean alive = true;
        private int permission = PackageManager.PERMISSION_DENIED;
        private int uid = 1000;
        private int version = 13;
        private boolean rationale;
        private int requestedCode = -1;

        private RuntimeException permissionFailure;
        private Runnable onPermissionCheck;

        private boolean failAddPermissionResultOnce;
        private boolean failRemoveBinderReceivedOnce;

        private int addedBinderDead;
        private int addedPermissionResult;
        private int addedBinderReceived;

        private int removeAttemptsBinderReceived;
        private int removeAttemptsBinderDead;
        private int removeAttemptsPermissionResult;

        private Shizuku.OnBinderReceivedListener binderReceivedListener;
        private Shizuku.OnBinderDeadListener binderDeadListener;
        private Shizuku.OnRequestPermissionResultListener permissionResultListener;

        private int removedBinderReceived;
        private int removedBinderDead;
        private int removedPermissionResult;

        @Override
        public Object getBinderToken() {
            return binderToken;
        }

        @Override
        public boolean pingBinder() {
            return alive;
        }

        @Override
        public int checkSelfPermission() {
            if (onPermissionCheck != null) {
                onPermissionCheck.run();
            }
            if (permissionFailure != null) {
                throw permissionFailure;
            }
            return permission;
        }

        @Override
        public int getUid() {
            return uid;
        }

        @Override
        public int getVersion() {
            return version;
        }

        @Override
        public void requestPermission(int requestCode) {
            requestedCode = requestCode;
        }

        @Override
        public boolean shouldShowRequestPermissionRationale() {
            return rationale;
        }

        @Override
        public void addBinderReceivedListener(
                Shizuku.OnBinderReceivedListener listener) {
            addedBinderReceived++;
            binderReceivedListener = listener;
        }

        @Override
        public void removeBinderReceivedListener(
                Shizuku.OnBinderReceivedListener listener) {
            removeAttemptsBinderReceived++;
            if (failRemoveBinderReceivedOnce) {
                failRemoveBinderReceivedOnce = false;
                throw new IllegalStateException("Simulated removal failure");
            }
            if (binderReceivedListener == listener) {
                binderReceivedListener = null;
                removedBinderReceived++;
            }
        }

        @Override
        public void addBinderDeadListener(Shizuku.OnBinderDeadListener listener) {
            addedBinderDead++;
            binderDeadListener = listener;
        }

        @Override
        public void removeBinderDeadListener(Shizuku.OnBinderDeadListener listener) {
            removeAttemptsBinderDead++;
            if (binderDeadListener == listener) {
                binderDeadListener = null;
                removedBinderDead++;
            }
        }

        @Override
        public void addRequestPermissionResultListener(
                Shizuku.OnRequestPermissionResultListener listener) {
            addedPermissionResult++;
            if (failAddPermissionResultOnce) {
                failAddPermissionResultOnce = false;
                throw new IllegalStateException("Simulated registration failure");
            }
            permissionResultListener = listener;
        }

        @Override
        public void removeRequestPermissionResultListener(
                Shizuku.OnRequestPermissionResultListener listener) {
            removeAttemptsPermissionResult++;
            if (permissionResultListener == listener) {
                permissionResultListener = null;
                removedPermissionResult++;
            }
        }

        private void replaceBinder() {
            binderToken = new Object();
        }

        private void fireBinderReceived() {
            if (binderReceivedListener != null) {
                binderReceivedListener.onBinderReceived();
            }
        }

        private void fireBinderDead() {
            if (binderDeadListener != null) {
                binderDeadListener.onBinderDead();
            }
        }

        private void firePermissionResult(int requestCode, int grantResult) {
            if (permissionResultListener != null) {
                permissionResultListener.onRequestPermissionResult(
                        requestCode, grantResult);
            }
        }
    }
}
