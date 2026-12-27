package moe.shizuku.manager.adb

import android.annotation.TargetApi
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Observer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import rikka.core.ktx.unsafeLazy
import java.net.ConnectException

@TargetApi(Build.VERSION_CODES.R)
class AdbPairingService : Service() {

    companion object {

        const val notificationChannel = "adb_pairing"

        private const val tag = "AdbPairingService"

        private const val notificationId = 1
        private const val replyRequestId = 1
        private const val stopRequestId = 2
        private const val retryRequestId = 3
        private const val startAction = "start"
        private const val stopAction = "stop"
        private const val replyAction = "reply"
        private const val remoteInputResultKey = "paring_code"
        private const val portKey = "pairing_port"
        private const val mdnsGraceForDialogPortMs = 600L

        fun startIntent(context: Context): Intent {
            return Intent(context, AdbPairingService::class.java).setAction(startAction)
        }

        private fun stopIntent(context: Context): Intent {
            return Intent(context, AdbPairingService::class.java).setAction(stopAction)
        }

        private fun replyIntent(context: Context, port: Int): Intent {
            return Intent(context, AdbPairingService::class.java).setAction(replyAction).putExtra(portKey, port)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var pairingJob: Job? = null

    @Volatile
    private var activeClient: AdbPairingClient? = null

    private var adbMdns: AdbMdns? = null

    private var latestMdnsPort: Int = -1
    private var pendingAutoCode: String? = null
    private var pendingDialogPort: Int? = null
    private var lastAutoAttemptKey: String? = null
    private var lastPairingWasAuto: Boolean = false

    private val dialogPortFallbackRunnable = Runnable {
        val code = pendingAutoCode ?: return@Runnable
        val dialogPort = pendingDialogPort ?: return@Runnable
        if (started && latestMdnsPort <= 0 && dialogPort > 0 && pairingJob?.isActive != true) {
            Log.i(tag, "Using pairing port captured from dialog fallback: $dialogPort")
            submitAutomaticPairing(code, dialogPort)
        }
    }

    private val autoCodeListener = AutomaticPairingCode.Listener { code, port ->
        mainHandler.post {
            onAutoCodeCaptured(code, port)
        }
    }

    private val observer = Observer<Int> { port ->
        mainHandler.post {
            onMdnsPortUpdated(port)
        }
    }

    private var started = false

    override fun onCreate() {
        super.onCreate()

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                notificationChannel,
                getString(R.string.notification_channel_adb_pairing),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                setShowBadge(false)
                setAllowBubbles(false)
            })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = when (intent?.action) {
            startAction -> {
                onStart()
            }
            replyAction -> {
                lastPairingWasAuto = false
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(remoteInputResultKey) ?: ""
                val port = intent.getIntExtra(portKey, -1)
                if (port != -1) {
                    onInput(code.toString(), port)
                } else {
                    onStart()
                }
            }
            stopAction -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                null
            }
            else -> {
                return START_NOT_STICKY
            }
        }
        if (notification != null) {
            try {
                startForeground(notificationId, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)
            } catch (e: Throwable) {
                Log.e(tag, "startForeground failed", e)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && e is ForegroundServiceStartNotAllowedException) {
                    getSystemService(NotificationManager::class.java).notify(notificationId, notification)
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    override fun onTimeout(startId: Int) {
        stopAfterForegroundServiceTimeout(startId, "shortService")
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAfterForegroundServiceTimeout(startId, "foreground service type=$fgsType")
    }

    private fun stopAfterForegroundServiceTimeout(startId: Int, reason: String) {
        Log.w(tag, "Foreground service timeout reached ($reason); stopping pairing.")

        try {
            stopSearch()
        } catch (e: Throwable) {
            Log.w(tag, "Unable to stop mDNS discovery during timeout.", e)
        }

        activeClient?.close()
        pairingJob?.cancel()

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    private fun startSearch() {
        if (started) return
        started = true
        latestMdnsPort = -1
        pendingAutoCode = null
        pendingDialogPort = null
        lastAutoAttemptKey = null
        lastPairingWasAuto = false
        AutomaticPairingCode.registerListener(autoCodeListener)
        adbMdns = AdbMdns(this, AdbMdns.TLS_PAIRING, observer).apply { start() }
    }

    private fun stopSearch() {
        if (!started) return
        started = false
        mainHandler.removeCallbacks(dialogPortFallbackRunnable)
        AutomaticPairingCode.unregisterListener(autoCodeListener)
        pendingAutoCode = null
        pendingDialogPort = null
        adbMdns?.stop()
    }

    private fun onMdnsPortUpdated(port: Int) {
        Log.i(tag, "Pairing service port: $port")
        latestMdnsPort = port
        if (port <= 0) return

        mainHandler.removeCallbacks(dialogPortFallbackRunnable)

        val pendingCode = pendingAutoCode
        if (started && pendingCode != null && pairingJob?.isActive != true) {
            submitAutomaticPairing(pendingCode, port)
            return
        }

        val notification = createInputNotification(port)
        getSystemService(NotificationManager::class.java).notify(notificationId, notification)
    }

    private fun onAutoCodeCaptured(code: String, dialogPort: Int?) {
        if (!started || pairingJob?.isActive == true) return

        pendingAutoCode = code
        if (dialogPort != null && dialogPort > 0) {
            pendingDialogPort = dialogPort
        }

        if (latestMdnsPort > 0) {
            submitAutomaticPairing(code, latestMdnsPort)
            return
        }

        val effectiveDialogPort = pendingDialogPort
        if (effectiveDialogPort != null && effectiveDialogPort > 0) {
            mainHandler.removeCallbacks(dialogPortFallbackRunnable)
            mainHandler.postDelayed(dialogPortFallbackRunnable, mdnsGraceForDialogPortMs)
        }
    }

    private fun submitAutomaticPairing(code: String, port: Int) {
        val attemptKey = "$code:$port"
        if (attemptKey == lastAutoAttemptKey) return

        lastAutoAttemptKey = attemptKey
        lastPairingWasAuto = true
        pendingAutoCode = null
        pendingDialogPort = null
        mainHandler.removeCallbacks(dialogPortFallbackRunnable)

        Log.i(tag, "Submitting automatically captured pairing code on port $port")
        val notification = onInput(code, port)
        getSystemService(NotificationManager::class.java).notify(notificationId, notification)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        activeClient?.close()
        pairingJob?.cancel()
        serviceScope.cancel()
        stopSearch()
        super.onDestroy()
    }

    private fun onStart(): Notification {
        startSearch()
        return searchingNotification
    }

    private fun onInput(code: String, port: Int): Notification {
        if (pairingJob?.isActive == true) {
            Log.w(tag, "Ignoring duplicate pairing request.")
            return workingNotification
        }

        pairingJob = serviceScope.launch {
            var client: AdbPairingClient? = null
            try {
                val key = ManagerAdbIdentity.key
                currentCoroutineContext().ensureActive()

                val pairingClient = AdbPairingClient("127.0.0.1", port, code, key)
                client = pairingClient
                activeClient = pairingClient

                val success = pairingClient.use {
                    currentCoroutineContext().ensureActive()
                    it.start()
                }

                currentCoroutineContext().ensureActive()
                withContext(Dispatchers.Main.immediate) {
                    handleResult(success, null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                withContext(Dispatchers.Main.immediate) {
                    handleResult(false, e)
                }
            } finally {
                if (activeClient === client) {
                    activeClient = null
                }
            }
        }

        return workingNotification
    }

    private fun handleResult(success: Boolean, exception: Throwable?) {
        stopForeground(STOP_FOREGROUND_REMOVE)

        val title: String
        val text: String?

        if (success) {
            Log.i(tag, "Pair succeed")
            AdbPairingState.setPaired(true)
            WirelessAdbUnpairAccessibilityService.cancelLinkSync(this)

            title = getString(R.string.notification_adb_pairing_succeed_title)
            text = getString(R.string.notification_adb_pairing_succeed_text)

            stopSearch()

            if (lastPairingWasAuto) {
                AdbPairingAccessibilityService.requestReturnToApp()
            }
        } else {
            title = getString(R.string.notification_adb_pairing_failed_title)

            text = when (exception) {
                is ConnectException -> getString(R.string.cannot_connect_port)
                is AdbInvalidPairingCodeException -> getString(R.string.paring_code_is_wrong)
                is AdbKeyException -> getString(R.string.adb_error_key_store)
                else -> exception?.let { Log.getStackTraceString(it) }
            }

            if (exception != null) {
                Log.w(tag, "Pair failed", exception)
            } else {
                Log.w(tag, "Pair failed")
            }
        }

        getSystemService(NotificationManager::class.java).notify(
            notificationId,
            Notification.Builder(this, notificationChannel)
                .setColor(getColor(R.color.notification))
                .setSmallIcon(R.drawable.ic_system_icon)
                .setContentTitle(title)
                .setContentText(text)
                .build()
        )
        stopSelf()
    }

    private val stopNotificationAction by unsafeLazy {
        val pendingIntent = PendingIntent.getService(
            this,
            stopRequestId,
            stopIntent(this),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                PendingIntent.FLAG_IMMUTABLE
            else
                0
        )

        Notification.Action.Builder(
            null,
            getString(R.string.notification_adb_pairing_stop_searching),
            pendingIntent
        )
            .build()
    }

    private val replyNotificationAction by unsafeLazy {
        val remoteInput = RemoteInput.Builder(remoteInputResultKey).run {
            setLabel(getString(R.string.dialog_adb_pairing_paring_code))
            build()
        }

        val pendingIntent = PendingIntent.getForegroundService(
            this,
            replyRequestId,
            replyIntent(this, -1),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            else
                PendingIntent.FLAG_UPDATE_CURRENT
        )

        Notification.Action.Builder(
            null,
            getString(R.string.notification_adb_pairing_input_paring_code),
            pendingIntent
        )
            .addRemoteInput(remoteInput)
            .build()
    }

    private fun replyNotificationAction(port: Int): Notification.Action {
        val action = replyNotificationAction

        PendingIntent.getForegroundService(
            this,
            replyRequestId,
            replyIntent(this, port),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            else
                PendingIntent.FLAG_UPDATE_CURRENT
        )

        return action
    }

    private val searchingNotification by unsafeLazy {
        Notification.Builder(this, notificationChannel)
            .setColor(getColor(R.color.notification))
            .setSmallIcon(R.drawable.ic_system_icon)
            .setContentTitle(getString(R.string.notification_adb_pairing_searching_for_service_title))
            .addAction(stopNotificationAction)
            .build()
    }

    private fun createInputNotification(port: Int): Notification {
        return Notification.Builder(this, notificationChannel)
            .setColor(getColor(R.color.notification))
            .setContentTitle(getString(R.string.notification_adb_pairing_service_found_title))
            .setSmallIcon(R.drawable.ic_system_icon)
            .addAction(replyNotificationAction(port))
            .build()
    }

    private val workingNotification by unsafeLazy {
        Notification.Builder(this, notificationChannel)
            .setColor(getColor(R.color.notification))
            .setContentTitle(getString(R.string.notification_adb_pairing_working_title))
            .setSmallIcon(R.drawable.ic_system_icon)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
