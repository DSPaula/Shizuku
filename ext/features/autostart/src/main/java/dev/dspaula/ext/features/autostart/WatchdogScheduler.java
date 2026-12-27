package dev.dspaula.ext.features.autostart;

public interface WatchdogScheduler {
    void schedulePeriodic();
    void scheduleRecovery();
    void cancelAll();
}
