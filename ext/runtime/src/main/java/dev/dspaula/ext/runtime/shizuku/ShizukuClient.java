package dev.dspaula.ext.runtime.shizuku;

import android.content.pm.PackageManager;

/**
 * Instance-based contract for interacting with Shizuku.
 *
 * <p>This interface isolates the rest of the extension architecture from
 * Shizuku's static API.</p>
 */
public interface ShizukuClient extends AutoCloseable {

    /**
     * Starts observing Shizuku Binder and permission lifecycle events.
     *
     * <p>Implementations must make repeated calls safe.</p>
     */
    void start();

    /**
     * Returns the latest known Shizuku state.
     */
    ShizukuState getState();

    /**
     * Checks whether the current Shizuku Binder is alive.
     */
    boolean isBinderAlive();

    /**
     * Checks the current application's Shizuku permission.
     *
     * @return PackageManager.PERMISSION_GRANTED or
     *         PackageManager.PERMISSION_DENIED.
     * @throws IllegalStateException if Shizuku is unavailable.
     */
    int checkSelfPermission();

    /**
     * Indicates whether Shizuku permission is granted.
     */
    default boolean hasPermission() {
        return checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Returns the Shizuku server UID.
     *
     * @return the UID, or -1 when permission prevents determining it.
     * @throws IllegalStateException if the Binder is unavailable or the
     *         connection changes during the operation.
     */
    int getUid();

    /**
     * Returns the Shizuku server version.
     *
     * @return the version, or -1 when permission prevents determining it.
     * @throws IllegalStateException if the Binder is unavailable or the
     *         connection changes during the operation.
     */
    int getVersion();

    /**
     * Requests Shizuku permission.
     *
     * @param requestCode identifier returned with the permission result.
     */
    void requestPermission(int requestCode);

    /**
     * Checks whether a permission rationale should be displayed.
     */
    boolean shouldShowRequestPermissionRationale();

    /**
     * Registers a listener for future state changes and permission results.
     *
     * <p>Registering a listener does not deliver the current state, even if
     * this client has already been started. Call {@link #getState()} to
     * retrieve the latest known state.</p>
     *
     * @throws IllegalStateException if this client has been closed.
     */
    void addListener(Listener listener);

    /**
     * Removes a previously registered listener.
     *
     * @return true if the listener was registered and removed.
     */
    boolean removeListener(Listener listener);

    /**
     * Stops observing Shizuku events and releases registered listeners.
     *
     * <p>Repeated calls are safe. Notifications already selected for dispatch
     * may finish after this method returns; no cancellation of in-flight
     * listener callbacks is guaranteed.</p>
     */
    @Override
    void close();

    interface Listener {

        /**
         * Called when the known Shizuku state changes.
         */
        void onStateChanged(ShizukuState state);

        /**
         * Called when a permission request receives a result.
         */
        void onPermissionResult(int requestCode, int grantResult);
    }
}
