package dev.dspaula.ext.runtime.shizuku;

import android.content.pm.PackageManager;
import android.os.RemoteException;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import dev.dspaula.ext.runtime.shizuku.internal.ShizukuApi;
import dev.dspaula.ext.runtime.shizuku.internal.ShizukuApiImpl;

/**
 * ShizukuClient implementation backed by Shizuku's public API.
 */
public final class ShizukuClientImpl implements ShizukuClient {

    private final ShizukuApi api;

    private final Object lifecycleLock = new Object();
    private final Object registrationLock = new Object();
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();

    private volatile ShizukuState state = ShizukuState.UNAVAILABLE;

    private boolean started;
    private boolean closed;

    // Guarded by registrationLock; failed removals remain pending for retry.
    private boolean binderReceivedRegistered;
    private boolean binderDeadRegistered;
    private boolean permissionResultRegistered;

    private final rikka.shizuku.Shizuku.OnBinderReceivedListener binderReceivedListener =
            this::refreshState;

    private final rikka.shizuku.Shizuku.OnBinderDeadListener binderDeadListener =
            this::refreshState;

    private final rikka.shizuku.Shizuku.OnRequestPermissionResultListener permissionResultListener =
            this::onPermissionResult;

    public ShizukuClientImpl() {
        this(new ShizukuApiImpl());
    }

    ShizukuClientImpl(ShizukuApi api) {
        this.api = Objects.requireNonNull(api, "api");
    }

    @Override
    public void start() {
        synchronized (registrationLock) {
            synchronized (lifecycleLock) {
                if (closed) {
                    throw new IllegalStateException("ShizukuClient is closed");
                }

                if (started) {
                    return;
                }

                started = true;
            }

            try {
                if (!binderDeadRegistered) {
                    api.addBinderDeadListener(binderDeadListener);
                    binderDeadRegistered = true;
                }

                if (!permissionResultRegistered) {
                    api.addRequestPermissionResultListener(permissionResultListener);
                    permissionResultRegistered = true;
                }

                // Register sticky last: it may invoke its callback immediately.
                if (!binderReceivedRegistered) {
                    api.addBinderReceivedListener(binderReceivedListener);
                    binderReceivedRegistered = true;
                }
            } catch (RuntimeException exception) {
                synchronized (lifecycleLock) {
                    started = false;
                }

                cleanupRegisteredCallbacks(exception);
                throw exception;
            }
        }

        refreshState();
    }

    @Override
    public ShizukuState getState() {
        return state;
    }

    @Override
    public boolean isBinderAlive() {
        return api.pingBinder();
    }

    @Override
    public int checkSelfPermission() {
        return api.checkSelfPermission();
    }

    @Override
    public int getUid() {
        return api.getUid();
    }

    @Override
    public int getVersion() {
        return api.getVersion();
    }

    @Override
    public void requestPermission(int requestCode) {
        api.requestPermission(requestCode);
    }

    @Override
    public boolean shouldShowRequestPermissionRationale() {
        return api.shouldShowRequestPermissionRationale();
    }

    @Override
    public void addListener(Listener listener) {
        Objects.requireNonNull(listener, "listener");

        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("ShizukuClient is closed");
            }

            listeners.add(listener);
        }
    }

    @Override
    public boolean removeListener(Listener listener) {
        return listeners.remove(listener);
    }

    @Override
    public void close() {
        synchronized (registrationLock) {
            synchronized (lifecycleLock) {
                if (!closed) {
                    closed = true;
                    started = false;
                    state = ShizukuState.UNAVAILABLE;
                    listeners.clear();
                }
            }

            RuntimeException failure = cleanupRegisteredCallbacks(null);
            if (failure != null) {
                throw failure;
            }
        }
    }

    /**
     * Attempts every pending removal. Failed removals remain pending so a
     * subsequent close() call can retry them.
     */
    private RuntimeException cleanupRegisteredCallbacks(RuntimeException failure) {
        if (binderReceivedRegistered) {
            try {
                api.removeBinderReceivedListener(binderReceivedListener);
                binderReceivedRegistered = false;
            } catch (RuntimeException exception) {
                failure = accumulateFailure(failure, exception);
            }
        }

        if (binderDeadRegistered) {
            try {
                api.removeBinderDeadListener(binderDeadListener);
                binderDeadRegistered = false;
            } catch (RuntimeException exception) {
                failure = accumulateFailure(failure, exception);
            }
        }

        if (permissionResultRegistered) {
            try {
                api.removeRequestPermissionResultListener(permissionResultListener);
                permissionResultRegistered = false;
            } catch (RuntimeException exception) {
                failure = accumulateFailure(failure, exception);
            }
        }

        return failure;
    }

    private static RuntimeException accumulateFailure(
            RuntimeException primary, RuntimeException additional) {
        if (primary == null) {
            return additional;
        }

        if (primary != additional) {
            primary.addSuppressed(additional);
        }
        return primary;
    }

    private void refreshState() {
        synchronized (lifecycleLock) {
            if (!started || closed) {
                return;
            }
        }

        StateSnapshot snapshot = determineState();
        if (snapshot == null || !isCurrent(snapshot)) {
            return;
        }

        synchronized (lifecycleLock) {
            if (!started || closed || !isCurrent(snapshot) || state == snapshot.state) {
                return;
            }

            state = snapshot.state;
        }

        for (Listener listener : listeners) {
            if (!isActive()) {
                return;
            }

            try {
                listener.onStateChanged(snapshot.state);
            } catch (RuntimeException ignored) {
                // Isolate listener failures from other registered listeners.
            }
        }
    }

    /**
     * Returns null if the Binder changed while its state was being determined.
     */
    private StateSnapshot determineState() {
        Object binderToken = api.getBinderToken();
        boolean binderAlive = binderToken != null && api.pingBinder();

        if (!binderAlive) {
            return new StateSnapshot(
                    binderToken, false, ShizukuState.UNAVAILABLE);
        }

        ShizukuState resolvedState;

        try {
            resolvedState = api.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                    ? ShizukuState.READY
                    : ShizukuState.PERMISSION_DENIED;
        } catch (IllegalStateException | SecurityException exception) {
            resolvedState = ShizukuState.BINDER_ALIVE;
        } catch (RuntimeException exception) {
            if (!hasRemoteExceptionCause(exception)) {
                throw exception;
            }
            resolvedState = ShizukuState.BINDER_ALIVE;
        }

        if (!isSameLiveBinder(binderToken)) {
            return null;
        }

        return new StateSnapshot(binderToken, true, resolvedState);
    }

    private boolean isSameLiveBinder(Object expectedBinder) {
        return expectedBinder != null
                && api.getBinderToken() == expectedBinder
                && api.pingBinder();
    }

    private boolean isCurrent(StateSnapshot snapshot) {
        return api.getBinderToken() == snapshot.binderToken
                && api.pingBinder() == snapshot.binderAlive;
    }

    private static boolean hasRemoteExceptionCause(Throwable throwable) {
        Throwable current = throwable;

        while (current != null) {
            if (current instanceof RemoteException) {
                return true;
            }

            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }

        return false;
    }

    private void onPermissionResult(int requestCode, int grantResult) {
        if (!isActive()) {
            return;
        }

        refreshState();

        for (Listener listener : listeners) {
            if (!isActive()) {
                return;
            }

            try {
                listener.onPermissionResult(requestCode, grantResult);
            } catch (RuntimeException ignored) {
                // Isolate listener failures from other registered listeners.
            }
        }
    }

    private boolean isActive() {
        synchronized (lifecycleLock) {
            return started && !closed;
        }
    }

    private static final class StateSnapshot {

        private final Object binderToken;
        private final boolean binderAlive;
        private final ShizukuState state;

        private StateSnapshot(
                Object binderToken,
                boolean binderAlive,
                ShizukuState state) {
            this.binderToken = binderToken;
            this.binderAlive = binderAlive;
            this.state = state;
        }
    }
}
