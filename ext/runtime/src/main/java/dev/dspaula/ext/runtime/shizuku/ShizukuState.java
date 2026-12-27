package dev.dspaula.ext.runtime.shizuku;

/**
 * Represents the availability and authorization state of Shizuku.
 */
public enum ShizukuState {

    /**
     * Shizuku Binder is unavailable or not alive.
     */
    UNAVAILABLE,

    /**
     * Shizuku Binder is alive, but permission has not been established.
     */
    BINDER_ALIVE,

    /**
     * Shizuku Binder is alive, but this application lacks permission.
     */
    PERMISSION_DENIED,

    /**
     * Shizuku Binder is alive and this application has permission.
     */
    READY
}
