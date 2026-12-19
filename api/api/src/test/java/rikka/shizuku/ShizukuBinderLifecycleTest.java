package rikka.shizuku;

import static org.junit.Assert.*;

import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Bundle;
import android.os.RemoteException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.Shadows;
import android.os.Looper;

import moe.shizuku.server.IShizukuApplication;

import static rikka.shizuku.ShizukuApiConstants.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ShizukuBinderLifecycleTest {

    private static final String PACKAGE_NAME = "rikka.shizuku.test";
    private static final int SERVER_UID = 2000;
    private static final int SERVER_VERSION = 13;
    private static final int PATCH_VERSION = 5;
    private static final String SERVER_CONTEXT = "u:r:shell:s0";

    private static final class V13Binder extends Binder {
        boolean transactionReceived;
        String packageName;
        int apiVersion;
        IShizukuApplication application;
        IBinder.DeathRecipient deathRecipient;
        Runnable duringTransaction;
        boolean deferMetadata;

        @Override
        public void linkToDeath(IBinder.DeathRecipient recipient, int flags) {
            deathRecipient = recipient;
        }

        @Override
        public boolean unlinkToDeath(IBinder.DeathRecipient recipient, int flags) {
            return deathRecipient == recipient;
        }

        void simulateDeath() {
            assertNotNull("DeathRecipient was not registered", deathRecipient);
            deathRecipient.binderDied();
        }

        int responseUid = SERVER_UID;
        int responseVersion = SERVER_VERSION;
        String responseContext = SERVER_CONTEXT;

        void sendMetadata() throws RemoteException {
            Bundle response = new Bundle();
            response.putInt(BIND_APPLICATION_SERVER_UID, responseUid);
            response.putInt(BIND_APPLICATION_SERVER_VERSION, responseVersion);
            response.putInt(BIND_APPLICATION_SERVER_PATCH_VERSION, PATCH_VERSION);
            response.putString(BIND_APPLICATION_SERVER_SECONTEXT, responseContext);
            response.putBoolean(BIND_APPLICATION_PERMISSION_GRANTED, true);
            response.putBoolean(
                    BIND_APPLICATION_SHOULD_SHOW_REQUEST_PERMISSION_RATIONALE, false);
            application.bindApplication(response);
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code != 18) {
                return super.onTransact(code, data, reply, flags);
            }

            data.enforceInterface("moe.shizuku.server.IShizukuService");

            IBinder applicationBinder = data.readStrongBinder();
            int present = data.readInt();
            Bundle args = present != 0 ? Bundle.CREATOR.createFromParcel(data) : null;

            assertNotNull(applicationBinder);
            assertNotNull(args);

            packageName = args.getString(ATTACH_APPLICATION_PACKAGE_NAME);
            apiVersion = args.getInt(ATTACH_APPLICATION_API_VERSION);
            transactionReceived = true;

            application = IShizukuApplication.Stub.asInterface(applicationBinder);
            assertNotNull(application);

            if (duringTransaction != null) {
                Runnable action = duringTransaction;
                duringTransaction = null;
                action.run();
            }

            if (!deferMetadata) {
                sendMetadata();
            }

            reply.writeNoException();
            return true;
        }
    }

    private static final class LegacyBinder extends Binder {
        boolean v13Attempted;
        boolean v11Received;
        String packageName;
        IShizukuApplication application;
        IBinder.DeathRecipient deathRecipient;
        boolean deferMetadata;
        boolean supportV11 = true;

        void sendMetadata() throws RemoteException {
            Bundle response = new Bundle();
            response.putInt(BIND_APPLICATION_SERVER_UID, SERVER_UID);
            response.putInt(BIND_APPLICATION_SERVER_VERSION, 12);
            response.putInt(BIND_APPLICATION_SERVER_PATCH_VERSION, PATCH_VERSION);
            response.putString(BIND_APPLICATION_SERVER_SECONTEXT, SERVER_CONTEXT);
            response.putBoolean(BIND_APPLICATION_PERMISSION_GRANTED, true);
            response.putBoolean(
                    BIND_APPLICATION_SHOULD_SHOW_REQUEST_PERMISSION_RATIONALE, false);
            application.bindApplication(response);
        }

        @Override
        public void linkToDeath(IBinder.DeathRecipient recipient, int flags) {
            deathRecipient = recipient;
        }

        @Override
        public boolean unlinkToDeath(IBinder.DeathRecipient recipient, int flags) {
            return deathRecipient == recipient;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == 18) {
                v13Attempted = true;
                return false;
            }
            if (code != 14) return super.onTransact(code, data, reply, flags);
            if (!supportV11) return false;

            data.enforceInterface("moe.shizuku.server.IShizukuService");
            IBinder applicationBinder = data.readStrongBinder();
            packageName = data.readString();

            assertNotNull(applicationBinder);
            assertNotNull(packageName);
            application = IShizukuApplication.Stub.asInterface(applicationBinder);
            assertNotNull(application);
            v11Received = true;

            if (!deferMetadata) {
                sendMetadata();
            }

            reply.writeNoException();
            return true;
        }
    }

    @Test
    public void v13FalseFallsBackToV11AndReceivesMetadata() {
        LegacyBinder remote = new LegacyBinder();
        final int[] receivedCallbacks = {0};
        Shizuku.OnBinderReceivedListener listener =
                () -> receivedCallbacks[0]++;
        Shizuku.addBinderReceivedListener(listener);

        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertTrue("V13 transaction was not attempted", remote.v13Attempted);
            assertTrue("V11 fallback was not received", remote.v11Received);
            assertEquals(PACKAGE_NAME, remote.packageName);
            assertNotNull(remote.application);
            assertSame(remote, Shizuku.getBinder());
            assertTrue(Shizuku.pingBinder());
            assertEquals(SERVER_UID, Shizuku.getUid());
            assertEquals(12, Shizuku.getVersion());
            assertEquals(SERVER_CONTEXT, Shizuku.getSELinuxContext());
            assertEquals(1, receivedCallbacks[0]);
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
        }
    }

    @Test
    public void v11ReceivedListenerWaitsForDelayedMetadata() throws Exception {
        LegacyBinder remote = new LegacyBinder();
        remote.deferMetadata = true;
        final int[] callbacks = {0};
        Shizuku.OnBinderReceivedListener listener = () -> callbacks[0]++;

        Shizuku.addBinderReceivedListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);
            assertTrue(remote.v13Attempted);
            assertTrue(remote.v11Received);

            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("V11 listener ran before bindApplication metadata",
                    0, callbacks[0]);

            remote.sendMetadata();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(1, callbacks[0]);
            assertEquals(SERVER_UID, Shizuku.getUid());
            assertEquals(12, Shizuku.getVersion());
            assertEquals(SERVER_CONTEXT, Shizuku.getSELinuxContext());
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void preV11ConnectionNotifiesWithoutMetadata() {
        LegacyBinder remote = new LegacyBinder();
        remote.supportV11 = false;
        final int[] callbacks = {0};
        Shizuku.OnBinderReceivedListener listener = () -> callbacks[0]++;

        Shizuku.addBinderReceivedListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);
            assertTrue(remote.v13Attempted);
            assertFalse(remote.v11Received);

            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertSame(remote, Shizuku.getBinder());
            assertEquals("pre-V11 connection must still notify receipt",
                    1, callbacks[0]);
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void emptyReplyParcelReadExceptionBehavior() {
        Parcel reply = Parcel.obtain();
        try {
            assertEquals(0, reply.dataSize());
            try {
                reply.readException();
                System.out.println("EMPTY_REPLY_READ_EXCEPTION=NO_EXCEPTION");
            } catch (RuntimeException e) {
                System.out.println("EMPTY_REPLY_READ_EXCEPTION="
                        + e.getClass().getName() + ": " + e.getMessage());
            }
        } finally {
            reply.recycle();
        }
    }

    @Test
    public void v13ConnectionReceivesBinderAndMetadata() {
        V13Binder remote = new V13Binder();
        final int[] receivedCallbacks = {0};

        Shizuku.OnBinderReceivedListener listener =
                () -> receivedCallbacks[0]++;

        Shizuku.addBinderReceivedListener(listener);

        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);

            assertTrue("V13 transaction was not received", remote.transactionReceived);
            assertEquals(PACKAGE_NAME, remote.packageName);
            assertEquals(Shizuku.getLatestServiceVersion(), remote.apiVersion);

            assertSame(remote, Shizuku.getBinder());
            assertTrue(Shizuku.pingBinder());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, receivedCallbacks[0]);

            assertEquals(SERVER_UID, Shizuku.getUid());
            assertEquals(SERVER_VERSION, Shizuku.getVersion());
            assertEquals(SERVER_CONTEXT, Shizuku.getSELinuxContext());
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
        }
    }

    @Test
    public void v13ReceivedListenerWaitsForDelayedMetadata() throws Exception {
        V13Binder remote = new V13Binder();
        remote.deferMetadata = true;
        final int[] receivedCallbacks = {0};
        Shizuku.OnBinderReceivedListener listener =
                () -> receivedCallbacks[0]++;

        Shizuku.addBinderReceivedListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);
            assertTrue("V13 transaction was not received", remote.transactionReceived);

            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("Listener ran before asynchronous bindApplication metadata",
                    0, receivedCallbacks[0]);

            remote.sendMetadata();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(1, receivedCallbacks[0]);
            assertEquals(SERVER_UID, Shizuku.getUid());
            assertEquals(SERVER_VERSION, Shizuku.getVersion());
            assertEquals(SERVER_CONTEXT, Shizuku.getSELinuxContext());

            remote.sendMetadata();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("Duplicate metadata must not duplicate receipt callback",
                    1, receivedCallbacks[0]);
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void staleConnectionCannotOverwriteNewConnectionMetadata() throws Exception {
        V13Binder first = new V13Binder();
        V13Binder second = new V13Binder();
        second.responseUid = 3000;
        second.responseVersion = 14;
        second.responseContext = "u:r:second:s0";

        final int[] receivedCallbacks = {0};
        Shizuku.OnBinderReceivedListener listener =
                () -> receivedCallbacks[0]++;

        Shizuku.addBinderReceivedListener(listener);

        try {
            Shizuku.onBinderReceived(first, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(1, receivedCallbacks[0]);
            assertEquals(SERVER_UID, Shizuku.getUid());

            Shizuku.onBinderReceived(second, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(2, receivedCallbacks[0]);
            assertSame(second, Shizuku.getBinder());
            assertEquals(3000, Shizuku.getUid());
            assertEquals(14, Shizuku.getVersion());
            assertEquals("u:r:second:s0", Shizuku.getSELinuxContext());

            first.sendMetadata();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(2, receivedCallbacks[0]);
            assertSame(second, Shizuku.getBinder());
            assertEquals(3000, Shizuku.getUid());
            assertEquals(14, Shizuku.getVersion());
            assertEquals("u:r:second:s0", Shizuku.getSELinuxContext());
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
        }
    }

    @Test
    public void staleDeathRecipientCannotDisconnectNewConnection() {
        V13Binder first = new V13Binder();
        V13Binder second = new V13Binder();
        second.responseUid = 3000;
        second.responseVersion = 14;
        second.responseContext = "u:r:second:s0";

        final int[] deadCallbacks = {0};
        Shizuku.OnBinderDeadListener listener = () -> deadCallbacks[0]++;

        Shizuku.addBinderDeadListener(listener);

        try {
            Shizuku.onBinderReceived(first, PACKAGE_NAME);
            assertSame(first, Shizuku.getBinder());

            Shizuku.onBinderReceived(second, PACKAGE_NAME);
            assertSame(second, Shizuku.getBinder());

            first.simulateDeath();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertSame(second, Shizuku.getBinder());
            assertTrue(Shizuku.pingBinder());
            assertEquals(3000, Shizuku.getUid());
            assertEquals(14, Shizuku.getVersion());
            assertEquals("u:r:second:s0", Shizuku.getSELinuxContext());
            assertEquals("Old connection must not notify binder death",
                    0, deadCallbacks[0]);
        } finally {
            Shizuku.removeBinderDeadListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
        }
    }

    @Test
    public void replacedConnectionDuringAttachCannotPublishStaleCallback() {
        V13Binder first = new V13Binder();
        V13Binder second = new V13Binder();
        second.responseUid = 3000;
        second.responseVersion = 14;
        second.responseContext = "u:r:second:s0";

        first.duringTransaction =
                () -> Shizuku.onBinderReceived(second, PACKAGE_NAME);

        final int[] receivedCallbacks = {0};
        Shizuku.OnBinderReceivedListener listener =
                () -> receivedCallbacks[0]++;

        Shizuku.addBinderReceivedListener(listener);

        try {
            Shizuku.onBinderReceived(first, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertTrue("First V13 transaction did not execute",
                    first.transactionReceived);
            assertTrue("Second V13 transaction did not execute",
                    second.transactionReceived);
            assertSame(second, Shizuku.getBinder());
            assertEquals(3000, Shizuku.getUid());
            assertEquals(14, Shizuku.getVersion());
            assertEquals("u:r:second:s0", Shizuku.getSELinuxContext());
            assertEquals("Only the active connection may publish receipt",
                    1, receivedCallbacks[0]);
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
        }
    }

    @Test
    public void removedReceivedListenerDoesNotRunQueuedCallback() {
        V13Binder remote = new V13Binder();
        final int[] callbacks = {0};
        Shizuku.OnBinderReceivedListener listener = () -> callbacks[0]++;

        Shizuku.addBinderReceivedListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);

            assertTrue(Shizuku.removeBinderReceivedListener(listener));
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(0, callbacks[0]);
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void disconnectedBinderDoesNotRunQueuedReceivedCallback() {
        V13Binder remote = new V13Binder();
        final int[] callbacks = {0};
        Shizuku.OnBinderReceivedListener listener = () -> callbacks[0]++;

        Shizuku.addBinderReceivedListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);

            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(0, callbacks[0]);
            assertNull(Shizuku.getBinder());
        } finally {
            Shizuku.removeBinderReceivedListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void removedDeadListenerDoesNotRunQueuedCallback() {
        V13Binder remote = new V13Binder();
        final int[] callbacks = {0};
        Shizuku.OnBinderDeadListener listener = () -> callbacks[0]++;

        Shizuku.addBinderDeadListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);

            assertTrue(Shizuku.removeBinderDeadListener(listener));
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(0, callbacks[0]);
        } finally {
            Shizuku.removeBinderDeadListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void removedPermissionListenerDoesNotRunQueuedCallback() throws Exception {
        V13Binder remote = new V13Binder();
        final int[] callbacks = {0};

        Shizuku.OnRequestPermissionResultListener listener =
                (requestCode, result) -> callbacks[0]++;

        Shizuku.addRequestPermissionResultListener(listener, new Handler(Looper.getMainLooper()));
        try {
            Shizuku.onBinderReceived(remote, PACKAGE_NAME);

            Bundle result = new Bundle();
            result.putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, true);
            remote.application.dispatchRequestPermissionResult(77, result);

            assertTrue(Shizuku.removeRequestPermissionResultListener(listener));
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(0, callbacks[0]);
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener);
            Shizuku.onBinderReceived(null, PACKAGE_NAME);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

}
