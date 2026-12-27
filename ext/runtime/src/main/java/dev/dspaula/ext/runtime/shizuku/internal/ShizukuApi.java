package dev.dspaula.ext.runtime.shizuku.internal;

import rikka.shizuku.Shizuku;

/**
 * Internal boundary around Shizuku's static API.
 *
 * <p>Allows the runtime client to be tested without a real Shizuku Binder.</p>
 */
public interface ShizukuApi {

    Object getBinderToken();

    boolean pingBinder();

    int checkSelfPermission();

    int getUid();

    int getVersion();

    void requestPermission(int requestCode);

    boolean shouldShowRequestPermissionRationale();

    void addBinderReceivedListener(Shizuku.OnBinderReceivedListener listener);

    void removeBinderReceivedListener(Shizuku.OnBinderReceivedListener listener);

    void addBinderDeadListener(Shizuku.OnBinderDeadListener listener);

    void removeBinderDeadListener(Shizuku.OnBinderDeadListener listener);

    void addRequestPermissionResultListener(
            Shizuku.OnRequestPermissionResultListener listener);

    void removeRequestPermissionResultListener(
            Shizuku.OnRequestPermissionResultListener listener);
}
