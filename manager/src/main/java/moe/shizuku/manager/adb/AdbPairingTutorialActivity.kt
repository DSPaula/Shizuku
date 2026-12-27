package moe.shizuku.manager.adb

import android.app.AppOpsManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.view.isGone
import androidx.core.view.isVisible
import moe.shizuku.manager.AppConstants
import moe.shizuku.manager.app.AppBarActivity
import moe.shizuku.manager.databinding.AdbPairingTutorialActivityBinding
import rikka.compatibility.DeviceCompatibility

@RequiresApi(Build.VERSION_CODES.R)
class AdbPairingTutorialActivity : AppBarActivity() {
    companion object {
        const val EXTRA_OPEN_WIRELESS_DEBUGGING =
            "moe.shizuku.manager.adb.EXTRA_OPEN_WIRELESS_DEBUGGING"
    }

    private lateinit var binding: AdbPairingTutorialActivityBinding

    private var notificationEnabled: Boolean = false
    private var wirelessDebuggingOpened: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = this

        // El flujo de Link/Emparejamiento nunca debe activar el observador de Unlink.
        WirelessAdbUnpairAccessibilityService.cancelNavigation(context)

        binding = AdbPairingTutorialActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        notificationEnabled = isNotificationEnabled()

        if (notificationEnabled && !AdbPairingState.isPaired()) {
            startPairingService()
        }

        binding.apply {
            syncNotificationEnabled()

            if (DeviceCompatibility.isMiui()) {
                miui.isVisible = true
            }

            developerOptions.setOnClickListener {
                WirelessAdbUnpairAccessibilityService.cancelNavigation(context)
                WirelessAdbUnpairAccessibilityService.requestLinkSync(context)
                val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                intent.putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                }
            }

            notificationOptions.setOnClickListener {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                }
            }
        }

        openWirelessDebuggingIfRequested()
    }

    private fun syncNotificationEnabled() {
        binding.apply {
            step1.isVisible = notificationEnabled
            step2.isVisible = notificationEnabled
            step3.isVisible = notificationEnabled
            network.isVisible = notificationEnabled
            notification.isVisible = notificationEnabled
            notificationDisabled.isGone = notificationEnabled
        }
    }

    private fun isNotificationEnabled(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel(AdbPairingService.notificationChannel)
        return nm.areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }

    override fun onResume() {
        super.onResume()

        val newNotificationEnabled = isNotificationEnabled()
        if (newNotificationEnabled != notificationEnabled) {
            notificationEnabled = newNotificationEnabled
            syncNotificationEnabled()

            if (newNotificationEnabled) {
                WirelessAdbUnpairAccessibilityService.cancelNavigation(this)
                if (!AdbPairingState.isPaired()) {
                    startPairingService()
                }
                openWirelessDebuggingIfRequested()
            }
        }
    }

    private fun startPairingService() {
        WirelessAdbUnpairAccessibilityService.cancelNavigation(this)
        val intent = AdbPairingService.startIntent(this)
        try {
            startForegroundService(intent)
        } catch (e: Throwable) {
            Log.e(AppConstants.TAG, "startForegroundService", e)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && e is ForegroundServiceStartNotAllowedException
            ) {
                val mode = getSystemService(AppOpsManager::class.java)
                    .noteOpNoThrow("android:start_foreground", android.os.Process.myUid(), packageName, null, null)
                if (mode == AppOpsManager.MODE_ERRORED) {
                    Toast.makeText(this, "OP_START_FOREGROUND is denied. What are you doing?", Toast.LENGTH_LONG).show()
                }
                startService(intent)
            }
        }
    }

    private fun openWirelessDebuggingIfRequested() {
        if (!intent.getBooleanExtra(EXTRA_OPEN_WIRELESS_DEBUGGING, false)) {
            return
        }

        if (!notificationEnabled || wirelessDebuggingOpened) {
            return
        }

        wirelessDebuggingOpened = true
        WirelessAdbUnpairAccessibilityService.cancelNavigation(this)
        WirelessAdbUnpairAccessibilityService.requestLinkSync(this)

        val packageName = "com.android.settings"

        val tileIntent = Intent(
            "android.service.quicksettings.action.QS_TILE_PREFERENCES"
        ).apply {
            setClassName(
                packageName,
                "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity"
            )
            putExtra(
                "android.intent.extra.COMPONENT_NAME",
                ComponentName(
                    packageName,
                    "com.android.settings.development.qstile.DevelopmentTiles\$WirelessDebugging"
                )
            )
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

        val fallbackIntent = Intent(
            Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
        ).apply {
            putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

        try {
            startActivity(tileIntent)
            Log.i(AppConstants.TAG, "Opening native Wireless debugging for pairing")
            finish()
        } catch (primaryError: Throwable) {
            try {
                startActivity(fallbackIntent)
                Log.w(
                    AppConstants.TAG,
                    "Using developer-settings fallback for Wireless debugging",
                    primaryError
                )
                finish()
            } catch (fallbackError: Throwable) {
                wirelessDebuggingOpened = false
                WirelessAdbUnpairAccessibilityService.cancelLinkSync(this)
                Log.e(
                    AppConstants.TAG,
                    "Unable to open Wireless debugging",
                    fallbackError
                )
            }
        }
    }
}
