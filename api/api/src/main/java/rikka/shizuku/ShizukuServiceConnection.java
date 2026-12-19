package rikka.shizuku;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import moe.shizuku.server.IShizukuServiceConnection;

class ShizukuServiceConnection extends IShizukuServiceConnection.Stub {

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private final Object lock = new Object();
    private final Set<ServiceConnection> connections = new HashSet<>();
    private final ComponentName componentName;
    private IBinder binder;
    private boolean dead = false;
    private long callbackGeneration = 0;

    public ShizukuServiceConnection(Shizuku.UserServiceArgs args) {
        this.componentName = args.componentName;
    }

    public void addConnection(@Nullable ServiceConnection conn) {
        if (conn != null) {
            synchronized (lock) {
                if (!dead) {
                    connections.add(conn);
                }
            }
        }
    }

    public void removeConnection(@Nullable ServiceConnection conn) {
        if (conn != null) {
            synchronized (lock) {
                connections.remove(conn);
            }
        }
    }

    public void clearConnections() {
        synchronized (lock) {
            callbackGeneration++;
            connections.clear();
        }
    }

    @Override
    public void connected(IBinder binder) {
        final long generation;
        synchronized (lock) {
            if (dead) return;
            this.binder = binder;
            generation = callbackGeneration;
        }

        MAIN_HANDLER.post(() -> {
            List<ServiceConnection> snapshot;
            synchronized (lock) {
                if (dead || callbackGeneration != generation) return;
                snapshot = new ArrayList<>(connections);
            }

            for (ServiceConnection conn : snapshot) {
                synchronized (lock) {
                    if (dead || callbackGeneration != generation) return;
                    if (!connections.contains(conn)) continue;
                }
                conn.onServiceConnected(componentName, binder);
            }
        });

        // Hold the binder, or linkToDeath will not work after reference to
        // the binder is dropped.
        try {
            binder.linkToDeath(this::died, 0);
        } catch (RemoteException ignored) {
        }
    }

    @Override
    public void died() {
        final long generation;
        synchronized (lock) {
            if (dead) return;
            dead = true;
            binder = null;
            generation = callbackGeneration;
        }

        ShizukuServiceConnections.remove(this);

        MAIN_HANDLER.post(() -> {
            List<ServiceConnection> snapshot;
            synchronized (lock) {
                if (callbackGeneration != generation) return;
                snapshot = new ArrayList<>(connections);
            }

            for (ServiceConnection conn : snapshot) {
                synchronized (lock) {
                    if (callbackGeneration != generation) return;
                    if (!connections.contains(conn)) continue;
                }
                conn.onServiceDisconnected(componentName);
            }

            synchronized (lock) {
                if (callbackGeneration == generation) {
                    connections.clear();
                }
            }
        });
    }
}
