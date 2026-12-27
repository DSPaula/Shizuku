package dev.dspaula.ext.app;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Configuration;

import java.io.File;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;
import dev.dspaula.ext.features.autostart.AutostartController;
import dev.dspaula.ext.features.autostart.AutostartExecutionGate;
import dev.dspaula.ext.features.autostart.AutostartOperationProvider;
import dev.dspaula.ext.features.autostart.AutostartWorker;
import dev.dspaula.ext.features.autostart.AutostartWorkerFactory;
import dev.dspaula.ext.features.autostart.SharedPreferencesAutostartPreferences;
import dev.dspaula.ext.features.autostart.SharedPreferencesWatchdogPreferences;
import dev.dspaula.ext.features.autostart.WatchdogController;
import dev.dspaula.ext.features.autostart.WatchdogWorker;
import dev.dspaula.ext.features.autostart.WorkManagerAutostartScheduler;
import dev.dspaula.ext.features.autostart.WorkManagerWatchdogScheduler;
import dev.dspaula.ext.runtime.ShizukuRuntime;
import dev.dspaula.ext.runtime.ShizukuRuntimeFactory;
import dev.dspaula.ext.runtime.shizuku.ShizukuClient;
import dev.dspaula.ext.runtime.shizuku.ShizukuState;
import dev.dspaula.ext.features.network.NetworkPreferences;
import dev.dspaula.ext.features.network.SharedPreferencesNetworkPreferences;
import dev.dspaula.ext.features.updater.ApkDownloaderAndVerifier;
import dev.dspaula.ext.features.updater.GitHubReleaseClient;
import dev.dspaula.ext.features.updater.SharedPreferencesUpdaterPreferences;
import dev.dspaula.ext.features.updater.UpdaterPreferences;
import dev.dspaula.ext.features.devhide.AndroidSystemSettingsAccessor;
import dev.dspaula.ext.features.devhide.DevhideController;
import dev.dspaula.ext.features.devhide.DevhidePreferences;
import dev.dspaula.ext.features.devhide.SharedPreferencesDevhidePreferences;
import dev.dspaula.ext.runtime.start.ShizukuStartOperation;
import dev.dspaula.ext.runtime.start.adb.AdbTcpModeActivator;
import dev.dspaula.ext.runtime.start.adb.PairingCodeProvider;
import dev.dspaula.ext.runtime.start.adb.SharedAdbIdentity;

public final class ExtAppComposition {

    private static final String TCP_HOST = "127.0.0.1";
    private static final String DIAGNOSTICS_FILE = "shizuku_diagnostics.log";

    private static volatile ExtAppComposition instance;

    private final Context applicationContext;
    private final AutostartExecutionGate executionGate;
    private final DiagnosticLog diagnosticLog;
    private final SharedPreferencesAutostartPreferences autostartPreferences;
    private final SharedPreferencesWatchdogPreferences watchdogPreferences;
    private final SharedPreferencesNetworkPreferences networkPreferences;
    private final SharedPreferencesUpdaterPreferences updaterPreferences;
    private final SharedPreferencesDevhidePreferences devhidePreferences;
    private final DevhideController devhideController;
    private final AutostartOperationProvider operationProvider;
    private final AutostartWorkerFactory workerFactory;

    private ShizukuRuntime runtime;
    private SharedAdbIdentity adbIdentity;
    private PairingCodeProvider pairingCodeProvider;
    private AutostartController autostartController;
    private WatchdogController watchdogController;
    private AdbTcpModeActivator tcpModeActivator;
    private ShizukuClient.Listener binderListener;

    private ExtAppComposition(Context context) {
        applicationContext = context.getApplicationContext();
        executionGate = new AutostartExecutionGate();
        diagnosticLog = new DiagnosticLog();
        diagnosticLog.bindFile(new File(applicationContext.getFilesDir(), DIAGNOSTICS_FILE));

        SharedPreferences autostartPrefs = applicationContext.getSharedPreferences(
                SharedPreferencesAutostartPreferences.PREFERENCES_NAME,
                Context.MODE_PRIVATE
        );
        autostartPreferences = new SharedPreferencesAutostartPreferences(autostartPrefs);

        SharedPreferences watchdogPrefs = applicationContext.getSharedPreferences(
                SharedPreferencesWatchdogPreferences.PREFERENCES_NAME,
                Context.MODE_PRIVATE
        );
        watchdogPreferences = new SharedPreferencesWatchdogPreferences(watchdogPrefs);

        SharedPreferences networkPrefs = applicationContext.getSharedPreferences(
                SharedPreferencesNetworkPreferences.PREFERENCES_NAME,
                Context.MODE_PRIVATE
        );
        networkPreferences = new SharedPreferencesNetworkPreferences(networkPrefs);

        SharedPreferences updaterPrefs = applicationContext.getSharedPreferences(
                SharedPreferencesUpdaterPreferences.PREFERENCES_NAME,
                Context.MODE_PRIVATE
        );
        updaterPreferences = new SharedPreferencesUpdaterPreferences(updaterPrefs);

        SharedPreferences devhidePrefs = applicationContext.getSharedPreferences(
                SharedPreferencesDevhidePreferences.PREFERENCES_NAME,
                Context.MODE_PRIVATE
        );
        devhidePreferences = new SharedPreferencesDevhidePreferences(devhidePrefs);
        devhideController = new DevhideController(
                devhidePreferences,
                new AndroidSystemSettingsAccessor(applicationContext),
                diagnosticLog
        );
        devhideController.reconcileStaleSnapshot();

        operationProvider = new AutostartOperationProvider() {
            @Override
            public ShizukuStartOperation getStartOperation() {
                return getOrCreateRuntime().getStartOperation();
            }
        };

        workerFactory = new AutostartWorkerFactory(
                operationProvider,
                executionGate,
                autostartPreferences,
                watchdogPreferences,
                diagnosticLog
        );
    }

    public static ExtAppComposition getInstance(Context context) {
        ExtAppComposition current = instance;
        if (current == null) {
            synchronized (ExtAppComposition.class) {
                current = instance;
                if (current == null) {
                    current = new ExtAppComposition(context);
                    instance = current;
                }
            }
        }
        return current;
    }

    public static Configuration createWorkManagerConfiguration(Context context) {
        return new Configuration.Builder()
                .setWorkerFactory(getInstance(context).workerFactory)
                .build();
    }

    public void initialize(@NonNull SharedAdbIdentity identity) {
        initialize(identity, null);
    }

    public synchronized void initialize(
            @NonNull SharedAdbIdentity identity,
            PairingCodeProvider pairingCodeProvider) {
        if (adbIdentity == null) {
            adbIdentity = java.util.Objects.requireNonNull(identity, "identity");
        } else if (adbIdentity != identity) {
            throw new IllegalStateException("A different ADB identity was already supplied");
        }
        if (this.pairingCodeProvider == null) {
            this.pairingCodeProvider = pairingCodeProvider;
        } else if (pairingCodeProvider != null
                && this.pairingCodeProvider != pairingCodeProvider) {
            throw new IllegalStateException(
                    "A different pairing code provider was already supplied");
        }
        if (autostartController != null) {
            return;
        }

        ShizukuRuntime sharedRuntime = getOrCreateRuntime();

        WorkManagerAutostartScheduler scheduler =
                new WorkManagerAutostartScheduler(
                        applicationContext,
                        AutostartWorker.class
                );

        AutostartController controller = new AutostartController(
                autostartPreferences,
                scheduler,
                executionGate,
                new AndroidAutostartComponentController(applicationContext)
        );

        controller.reconcileComponentState();

        WorkManagerWatchdogScheduler watchdogScheduler =
                new WorkManagerWatchdogScheduler(
                        applicationContext,
                        WatchdogWorker.class
                );

        WatchdogController localWatchdog = new WatchdogController(
                watchdogPreferences,
                autostartPreferences,
                watchdogScheduler,
                diagnosticLog
        );

        ShizukuClient.Listener listener = new ShizukuClient.Listener() {
            @Override
            public void onStateChanged(ShizukuState state) {
                boolean alive = sharedRuntime.getShizukuClient().isBinderAlive();
                if (alive) {
                    controller.onBinderAvailableExternally();
                } else {
                    executionGate.clearExternalBinderAvailable();
                }
                localWatchdog.onBinderStateChanged(alive);
            }

            @Override
            public void onPermissionResult(int requestCode, int grantResult) {
            }
        };

        ShizukuClient client = sharedRuntime.getShizukuClient();
        try {
            client.addListener(listener);
            client.start();

            boolean alive = client.isBinderAlive();
            if (alive) {
                controller.onBinderAvailableExternally();
            }
            localWatchdog.reconcile(alive);
        } catch (RuntimeException failure) {
            try {
                client.removeListener(listener);
            } catch (RuntimeException cleanupFailure) {
                if (cleanupFailure != failure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }

        binderListener = listener;
        autostartController = controller;
        watchdogController = localWatchdog;
    }

    public synchronized AutostartController getAutostartController() {
        if (autostartController == null) {
            throw new IllegalStateException(
                    "ExtAppComposition.initialize() has not been called"
            );
        }
        return autostartController;
    }

    public synchronized WatchdogController getWatchdogController() {
        if (watchdogController == null) {
            throw new IllegalStateException(
                    "ExtAppComposition.initialize() has not been called"
            );
        }
        return watchdogController;
    }

    public DiagnosticLog getDiagnosticLog() {
        return diagnosticLog;
    }

    public NetworkPreferences getNetworkPreferences() {
        return networkPreferences;
    }

    public UpdaterPreferences getUpdaterPreferences() {
        return updaterPreferences;
    }

    public DevhidePreferences getDevhidePreferences() {
        return devhidePreferences;
    }

    public DevhideController getDevhideController() {
        return devhideController;
    }

    public GitHubReleaseClient getGitHubReleaseClient() {
        return new GitHubReleaseClient(diagnosticLog);
    }

    public ApkDownloaderAndVerifier getApkDownloaderAndVerifier() {
        return new ApkDownloaderAndVerifier(applicationContext, diagnosticLog);
    }

    public synchronized AdbTcpModeActivator getTcpModeActivator() {
        if (adbIdentity == null) {
            throw new IllegalStateException(
                    "ExtAppComposition.initialize() has not been called"
            );
        }
        if (tcpModeActivator == null) {
            tcpModeActivator = ShizukuRuntimeFactory.createTcpModeActivator(
                    applicationContext,
                    TCP_HOST,
                    adbIdentity,
                    pairingCodeProvider,
                    networkPreferences,
                    diagnosticLog
            );
        }
        return tcpModeActivator;
    }

    public synchronized boolean isManualStopActive() {
        return autostartPreferences.getManualStopAtMillis() > 0L;
    }

    public synchronized ShizukuRuntime getRuntime() {
        return getOrCreateRuntime();
    }

    private synchronized ShizukuRuntime getOrCreateRuntime() {
        if (runtime == null) {
            if (adbIdentity == null) {
                throw new IllegalStateException("ADB identity has not been supplied");
            }
            runtime = ShizukuRuntimeFactory.create(
                    applicationContext,
                    TCP_HOST,
                    adbIdentity,
                    pairingCodeProvider,
                    networkPreferences
            );
        }
        return runtime;
    }
}
