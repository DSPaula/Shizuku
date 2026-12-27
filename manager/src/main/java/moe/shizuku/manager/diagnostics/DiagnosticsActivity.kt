package moe.shizuku.manager.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Toast
import dev.dspaula.ext.app.ExtAppComposition
import moe.shizuku.manager.R
import moe.shizuku.manager.adb.AdbPairingAccessibilityService
import moe.shizuku.manager.adb.AdbPairingState
import moe.shizuku.manager.adb.WirelessAdbUnpairAccessibilityService
import moe.shizuku.manager.app.AppBarActivity
import moe.shizuku.manager.utils.EnvironmentUtils
import moe.shizuku.manager.databinding.ActivityDiagnosticsBinding
import rikka.shizuku.Shizuku

class DiagnosticsActivity : AppBarActivity() {

    private lateinit var binding: ActivityDiagnosticsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityDiagnosticsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.diagnostics_title)

        val diagnosticLog = ExtAppComposition.getInstance(this).getDiagnosticLog()

        binding.refreshButton.setOnClickListener {
            renderDiagnostics()
        }

        binding.copyButton.setOnClickListener {
            val payload = buildString {
                append("=== Shizuku Diagnostics ===\n")
                append(binding.summaryText.text)
                append("\n\n=== Logs ===\n")
                append(binding.logText.text)
            }
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Shizuku Diagnostics", payload))
            Toast.makeText(this, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show()
        }

        binding.clearButton.setOnClickListener {
            diagnosticLog.clear()
            renderDiagnostics()
            Toast.makeText(this, R.string.diagnostics_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        renderDiagnostics()
    }

    private fun renderDiagnostics() {
        val composition = ExtAppComposition.getInstance(this)
        val running = Shizuku.pingBinder()
        val uid = if (running) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1
        val apiVersion = if (running) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1
        val paired = AdbPairingState.isPaired()
        val autostart = composition.getAutostartController().isAutostartEnabled()
        val watchdog = composition.getWatchdogController().isWatchdogEnabled()
        val manualStop = composition.isManualStopActive()
        val networkPrefs = composition.getNetworkPreferences()
        val tcpEnabled = networkPrefs.isTcpModeEnabled()
        val tcpAuthPort = networkPrefs.getLastAuthenticatedTcpPort()
        val tcpSysPort = EnvironmentUtils.getAdbTcpPort()
        val devhideHidden = composition.getDevhideController().isHidden()
        val devhideTarget = composition.getDevhidePreferences().getHiddenForPackage()
        val batteryUnrestricted = getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(packageName) == true

        val enabledAccessibility = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()

        val pairingA11y = isServiceEnabled(
            enabledAccessibility,
            AdbPairingAccessibilityService::class.java.name
        )
        val unpairA11y = isServiceEnabled(
            enabledAccessibility,
            WirelessAdbUnpairAccessibilityService::class.java.name
        )

        val socInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "${Build.HARDWARE} / ${Build.SOC_MODEL}"
        } else {
            Build.HARDWARE
        }

        binding.summaryText.text = buildString {
            append("Server: ").append(if (running) "Running (uid=$uid, api=$apiVersion)" else "Stopped")
            append('\n')
            append("Pairing indicator: ").append(if (paired) "Linked" else "Unlinked")
            append('\n')
            append("Autostart: ").append(if (autostart) "Enabled" else "Disabled")
            append(" | Watchdog: ").append(if (watchdog) "Enabled" else "Disabled")
            append('\n')
            append("Manual-stop lock: ").append(if (manualStop) "Active" else "Clear")
            append('\n')
            append("TCP mode: ").append(if (tcpEnabled) "Enabled" else "Disabled")
            append(" (authPort=").append(tcpAuthPort).append(", sysPort=").append(tcpSysPort).append(')')
            append('\n')
            append("Dev-options pause: ").append(if (devhideHidden) "Paused (" + (devhideTarget ?: "") + ")" else "Normal")
            append('\n')
            append("Battery optimization: ").append(if (batteryUnrestricted) "Unrestricted" else "Optimized (restricted)")
            append('\n')
            append("A11y pairing: ").append(if (pairingA11y) "ON" else "OFF")
            append(" | A11y unlink: ").append(if (unpairA11y) "ON" else "OFF")
            append('\n')
            append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            append(" (Android ").append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT).append(')')
            append('\n')
            append("SoC/ABI: ").append(socInfo).append(" [").append(Build.SUPPORTED_ABIS.joinToString()).append(']')
        }

        val logs = composition.getDiagnosticLog().formatAll()
        binding.logText.text = if (logs.isBlank()) {
            getString(R.string.diagnostics_logs_empty)
        } else {
            logs
        }

        binding.logScroll.post {
            binding.logScroll.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun isServiceEnabled(rawList: String, className: String): Boolean {
        val expected = ComponentName(this, className).flattenToString()
        val shortExpected = ComponentName(this, className).flattenToShortString()
        return rawList.split(':').any {
            it.equals(expected, ignoreCase = true) || it.equals(shortExpected, ignoreCase = true)
        }
    }
}
