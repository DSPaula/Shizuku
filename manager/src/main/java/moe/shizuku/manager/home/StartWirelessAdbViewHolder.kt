package moe.shizuku.manager.home

import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.app.AppOpsManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.method.LinkMovementMethod
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import moe.shizuku.manager.Helps
import moe.shizuku.manager.R
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.adb.AdbPairingTutorialActivity
import moe.shizuku.manager.adb.WirelessAdbUnpairAccessibilityService
import moe.shizuku.manager.databinding.HomeItemContainerBinding
import moe.shizuku.manager.databinding.HomeStartWirelessAdbBinding
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.starter.StarterActivity
import moe.shizuku.manager.utils.CustomTabsHelper
import moe.shizuku.manager.utils.EnvironmentUtils
import rikka.core.content.asActivity
import rikka.html.text.HtmlCompat
import rikka.recyclerview.BaseViewHolder
import rikka.recyclerview.BaseViewHolder.Creator
import rikka.shizuku.Shizuku

data class WirelessAdbUiState(
    val running: Boolean,
    val paired: Boolean
)

class StartWirelessAdbViewHolder(
    private val binding: HomeStartWirelessAdbBinding,
    root: View
) : BaseViewHolder<WirelessAdbUiState>(root) {

    companion object {
        val CREATOR = Creator<WirelessAdbUiState> { inflater: LayoutInflater, parent: ViewGroup? ->
            val outer = HomeItemContainerBinding.inflate(inflater, parent, false)
            val inner = HomeStartWirelessAdbBinding.inflate(inflater, outer.root, true)
            StartWirelessAdbViewHolder(inner, outer.root)
        }
    }

    init {
        binding.button1.setOnClickListener { v: View ->
            if (Shizuku.pingBinder()) {
                ShizukuStopAction.show(v.context)
            } else {
                onAdbClicked(v.context)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            binding.button3.setOnClickListener { v: View ->
                CustomTabsHelper.launchUrlOrCopy(v.context, Helps.ADB_ANDROID11.get())
            }
            binding.button2.setOnClickListener { v: View ->
                if (data?.paired == true) {
                    onUnlinkClicked(v.context)
                } else {
                    onLinkClicked(v.context)
                }
            }
            binding.text1.movementMethod = LinkMovementMethod.getInstance()
            binding.text1.text = context.getString(R.string.home_wireless_adb_description)
                .toHtml(HtmlCompat.FROM_HTML_OPTION_TRIM_WHITESPACE)
        } else {
            binding.text1.text = context.getString(R.string.home_wireless_adb_description_pre_11)
                .toHtml(HtmlCompat.FROM_HTML_OPTION_TRIM_WHITESPACE)
            binding.button2.isVisible = false
            binding.button3.isVisible = false
        }
    }

    override fun onBind() {
        val state = data ?: return

        binding.button1.setText(
            if (state.running) R.string.home_wireless_adb_button_stop
            else R.string.home_root_button_start
        )
        binding.button1.setIconResource(
            if (state.running) R.drawable.ic_server_stop_24dp
            else R.drawable.ic_server_start_24dp
        )
        binding.button2.setText(
            if (state.paired) R.string.adb_unpair
            else R.string.adb_pair
        )
    }

    private fun onAdbClicked(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AdbDialogFragment().show(context.asActivity<FragmentActivity>().supportFragmentManager)
            return
        }

        val port = EnvironmentUtils.getAdbTcpPort()
        if (port > 0) {
            val host = "127.0.0.1"
            val intent = Intent(context, StarterActivity::class.java).apply {
                putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                putExtra(StarterActivity.EXTRA_HOST, host)
                putExtra(StarterActivity.EXTRA_PORT, port)
            }
            context.startActivity(intent)
        } else {
            WadbNotEnabledDialogFragment().show(context.asActivity<FragmentActivity>().supportFragmentManager)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun onLinkClicked(context: Context) {
        WirelessAdbUnpairAccessibilityService.cancelNavigation(context)
        WirelessAdbUnpairAccessibilityService.requestLinkSync(context)

        if ((context.display?.displayId ?: -1) > 0) {
            onPairClicked(context)
            return
        }

        if (!isPairingNotificationsEnabled(context)) {
            val intent = Intent(context, AdbPairingTutorialActivity::class.java).apply {
                putExtra(AdbPairingTutorialActivity.EXTRA_OPEN_WIRELESS_DEBUGGING, true)
            }
            context.startActivity(intent)
            return
        }

        // Iniciar búsqueda/servicio de emparejamiento y abrir directo Depuración inalámbrica.
        startPairingServiceSafely(context)
        enableWirelessDebuggingIfPermitted(context)
        if (!openWirelessDebuggingScreen(context)) {
            WirelessAdbUnpairAccessibilityService.cancelLinkSync(context)
            context.startActivity(Intent(context, AdbPairingTutorialActivity::class.java))
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun onUnlinkClicked(context: Context) {
        // Desvincular es completamente independiente de si Shizuku está corriendo o detenido.
        if (!WirelessAdbUnpairAccessibilityService.isEnabled(context)) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.wireless_adb_accessibility_label)
                .setMessage(R.string.wireless_adb_accessibility_enable_hint)
                .setPositiveButton(R.string.wireless_adb_open_accessibility) { _, _ ->
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                }
                .setNegativeButton(R.string.wireless_adb_open_settings_manually) { _, _ ->
                    launchUnlinkSettings(context)
                }
                .setNeutralButton(android.R.string.cancel, null)
                .show()
            return
        }

        launchUnlinkSettings(context)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun launchUnlinkSettings(context: Context) {
        // Asegura que Wireless debugging muestre la sección "Dispositivos emparejados"
        // incluso si el toggle estaba apagado, para ir directo a Detalles de shizuku.
        enableWirelessDebuggingIfPermitted(context)
        WirelessAdbUnpairAccessibilityService.requestNavigation(context)
        if (!openWirelessDebuggingScreen(context)) {
            WirelessAdbUnpairAccessibilityService.cancelNavigation(context)
            Log.e("ShizukuWirelessAdb", "Unable to open Wireless debugging settings")
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun openWirelessDebuggingScreen(context: Context): Boolean {
        val packageName = "com.android.settings"

        val tileIntent = Intent(
            "android.service.quicksettings.action.QS_TILE_PREFERENCES"
        ).apply {
            setClassName(
                packageName,
                "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity"
            )
            putExtra(
                Intent.EXTRA_COMPONENT_NAME,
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

        return runCatching {
            context.startActivity(tileIntent)
            true
        }.recoverCatching {
            context.startActivity(fallbackIntent)
            true
        }.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun isPairingNotificationsEnabled(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val channel = nm.getNotificationChannel(AdbPairingService.notificationChannel)
        return nm.areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun startPairingServiceSafely(context: Context) {
        val intent = AdbPairingService.startIntent(context)
        try {
            context.startForegroundService(intent)
        } catch (e: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                val mode = context.getSystemService(AppOpsManager::class.java)
                    ?.noteOpNoThrow("android:start_foreground", android.os.Process.myUid(), context.packageName, null, null)
                if (mode == AppOpsManager.MODE_ERRORED) {
                    Toast.makeText(context, "OP_START_FOREGROUND is denied.", Toast.LENGTH_LONG).show()
                }
                runCatching { context.startService(intent) }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun enableWirelessDebuggingIfPermitted(context: Context) {
        if (context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
            runCatching {
                val cr = context.contentResolver
                Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun onPairClicked(context: Context) {
        WirelessAdbUnpairAccessibilityService.cancelNavigation(context)

        if ((context.display?.displayId ?: -1) > 0) {
            AdbPairDialogFragment().show(context.asActivity<FragmentActivity>().supportFragmentManager)
        } else {
            context.startActivity(Intent(context, AdbPairingTutorialActivity::class.java))
        }
    }
}
