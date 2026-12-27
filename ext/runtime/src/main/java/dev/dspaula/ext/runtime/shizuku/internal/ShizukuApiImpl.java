package dev.dspaula.ext.runtime.shizuku.internal;

import android.os.IBinder;

import rikka.shizuku.Shizuku;

/**
 * Production adapter delegating to Shizuku's public static API.
 */
public final class ShizukuApiImpl implements ShizukuApi {

    @Override
    public IBinder getBinderToken() {
        return Shizuku.getBinder();
    }

    @Override
    public boolean pingBinder() {
        return Shizuku.pingBinder();
    }

    @Override
    public int checkSelfPermission() {
        return Shizuku.checkSelfPermission();
    }

    @Override
    public int getUid() {
        return Shizuku.getUid();
    }

    @Override
    public int getVersion() {
        return Shizuku.getVersion();
    }

    @Override
    public void requestPermission(int requestCode) {
        Shizuku.requestPermission(requestCode);
    }

    @Override
    public boolean shouldShowRequestPermissionRationale() {
        return Shizuku.shouldShowRequestPermissionRationale();
    }

    @Override
    public void addBinderReceivedListener(Shizuku.OnBinderReceivedListener listener) {
        Shizuku.addBinderReceivedListenerSticky(listener);
    }

    @Override
    public void removeBinderReceivedListener(Shizuku.OnBinderReceivedListener listener) {
        Shizuku.removeBinderReceivedListener(listener);
    }

    @Override
    public void addBinderDeadListener(Shizuku.OnBinderDeadListener listener) {
        Shizuku.addBinderDeadListener(listener);
    }

    @Override
    public void removeBinderDeadListener(Shizuku.OnBinderDeadListener listener) {
        Shizuku.removeBinderDeadListener(listener);
    }

    @Override
    public void addRequestPermissionResultListener(
            Shizuku.OnRequestPermissionResultListener listener) {
        Shizuku.addRequestPermissionResultListener(listener);
    }

    @Override
    public void removeRequestPermissionResultListener(
            Shizuku.OnRequestPermissionResultListener listener) {
        Shizuku.removeRequestPermissionResultListener(listener);
    }
}
