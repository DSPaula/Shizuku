package dev.dspaula.ext.features.autostart;

/** Persistent scheduling contract for automatic Shizuku startup. */
public interface AutostartScheduler {
    void enqueueUniqueStart();
    void enqueueExplicitStart();
    void cancelPendingStart();
}
