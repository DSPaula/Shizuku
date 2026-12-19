package rikka.shizuku;

import static org.junit.Assert.assertEquals;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ShizukuServiceConnectionTest {

    private ShizukuServiceConnection newConnection() {
        return new ShizukuServiceConnection(new Shizuku.UserServiceArgs(
                new ComponentName("rikka.shizuku.test", "rikka.shizuku.test.UserService")));
    }

    @Test
    public void connectedCallbacksCanRemoveThemselves() {
        ShizukuServiceConnection connection = newConnection();
        int[] callbacks = {0};

        ServiceConnection first = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                callbacks[0]++;
                connection.removeConnection(this);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {}
        };

        ServiceConnection second = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                callbacks[0]++;
                connection.removeConnection(this);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {}
        };

        connection.addConnection(first);
        connection.addConnection(second);

        try {
            connection.connected(new Binder());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, callbacks[0]);
        } finally {
            connection.clearConnections();
        }
    }

    @Test
    public void diedCallbacksCanRemoveThemselves() {
        ShizukuServiceConnection connection = newConnection();
        int[] callbacks = {0};

        ServiceConnection first = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {}

            @Override
            public void onServiceDisconnected(ComponentName name) {
                callbacks[0]++;
                connection.removeConnection(this);
            }
        };

        ServiceConnection second = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {}

            @Override
            public void onServiceDisconnected(ComponentName name) {
                callbacks[0]++;
                connection.removeConnection(this);
            }
        };

        connection.addConnection(first);
        connection.addConnection(second);

        try {
            connection.died();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, callbacks[0]);
        } finally {
            connection.clearConnections();
        }
    }
}
