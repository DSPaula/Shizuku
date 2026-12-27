package moe.shizuku.manager.home

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.method.LinkMovementMethod
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import moe.shizuku.manager.Helps
import moe.shizuku.manager.R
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
            // UNLINK: abrir Wireless debugging mediante la ruta pública de Android.
            binding.button2.setOnClickListener { v: View ->
                if (data?.paired == true) {
                    val context = v.context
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
                        // Conserva la pila de Ajustes para poder regresar
                        // después de pulsar Forget.
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }

                    val fallbackIntent = Intent(
                        Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                    ).apply {
                        putExtra(
                            ":settings:fragment_args_key",
                            "toggle_adb_wireless"
                        )
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }

                    WirelessAdbUnpairAccessibilityService.requestNavigation(context)

                    runCatching {
                        context.startActivity(tileIntent)
                    }.recoverCatching {
                        context.startActivity(fallbackIntent)
                    }.onFailure { error ->
                        WirelessAdbUnpairAccessibilityService.cancelNavigation(context)
                        Log.e(
                            "ShizukuWirelessAdb",
                            "Unable to open Wireless debugging settings",
                            error
                        )
                    }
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
        } else {
            val intent = Intent(
                context,
                AdbPairingTutorialActivity::class.java
            ).apply {
                putExtra(
                    AdbPairingTutorialActivity.EXTRA_OPEN_WIRELESS_DEBUGGING,
                    true
                )
            }
            context.startActivity(intent)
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
