package dev.dspaula.ext.features.autostart;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.ListenableWorker;
import androidx.work.WorkerFactory;
import androidx.work.WorkerParameters;

import java.util.Objects;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

/**
 * Injects the application-owned start operation into AutostartWorker and WatchdogWorker.
 */
public final class AutostartWorkerFactory extends WorkerFactory {

    private final AutostartOperationProvider operationProvider;
    private final AutostartExecutionGate executionGate;
    @Nullable
    private final AutostartPreferences autostartPreferences;
    @Nullable
    private final WatchdogPreferences watchdogPreferences;
    @Nullable
    private final DiagnosticLog diagnosticLog;

    public AutostartWorkerFactory(
            @NonNull AutostartOperationProvider operationProvider) {
        this(operationProvider, new AutostartExecutionGate());
    }

    public AutostartWorkerFactory(
            @NonNull AutostartOperationProvider operationProvider,
            @NonNull AutostartExecutionGate executionGate) {
        this(operationProvider, executionGate, null, null, null);
    }

    public AutostartWorkerFactory(
            @NonNull AutostartOperationProvider operationProvider,
            @NonNull AutostartExecutionGate executionGate,
            @Nullable AutostartPreferences autostartPreferences,
            @Nullable WatchdogPreferences watchdogPreferences,
            @Nullable DiagnosticLog diagnosticLog) {
        this.operationProvider = Objects.requireNonNull(operationProvider);
        this.executionGate = Objects.requireNonNull(executionGate);
        this.autostartPreferences = autostartPreferences;
        this.watchdogPreferences = watchdogPreferences;
        this.diagnosticLog = diagnosticLog;
    }

    @Nullable
    @Override
    public ListenableWorker createWorker(
            @NonNull Context appContext,
            @NonNull String workerClassName,
            @NonNull WorkerParameters workerParameters) {

        if (AutostartWorker.class.getName().equals(workerClassName)) {
            return new AutostartWorker(
                    appContext,
                    workerParameters,
                    operationProvider,
                    executionGate);
        }

        if (WatchdogWorker.class.getName().equals(workerClassName)) {
            AutostartPreferences resolvedAutostartPrefs = autostartPreferences != null
                    ? autostartPreferences
                    : new SharedPreferencesAutostartPreferences(
                            appContext.getSharedPreferences(
                                    SharedPreferencesAutostartPreferences.PREFERENCES_NAME,
                                    Context.MODE_PRIVATE));

            WatchdogPreferences resolvedWatchdogPrefs = watchdogPreferences != null
                    ? watchdogPreferences
                    : new SharedPreferencesWatchdogPreferences(
                            appContext.getSharedPreferences(
                                    SharedPreferencesWatchdogPreferences.PREFERENCES_NAME,
                                    Context.MODE_PRIVATE));

            return new WatchdogWorker(
                    appContext,
                    workerParameters,
                    operationProvider,
                    executionGate,
                    resolvedAutostartPrefs,
                    resolvedWatchdogPrefs,
                    diagnosticLog);
        }

        return null;
    }
}
