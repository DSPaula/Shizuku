package moe.shizuku.manager.home

import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.CancellationSignal
import android.os.Process
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.dspaula.ext.app.ExtAppComposition
import dev.dspaula.ext.core.start.StartResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbPairingState
import moe.shizuku.manager.adb.WirelessAdbUnpairAccessibilityService
import moe.shizuku.manager.app.AppBarActivity
import moe.shizuku.manager.databinding.AboutDialogBinding
import moe.shizuku.manager.databinding.HomeActivityBinding
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.management.appsViewModel
import moe.shizuku.manager.diagnostics.DiagnosticsActivity
import moe.shizuku.manager.settings.SettingsActivity
import moe.shizuku.manager.utils.AppIconCache
import rikka.core.ktx.unsafeLazy
import rikka.lifecycle.Status
import rikka.lifecycle.viewModels
import rikka.recyclerview.addEdgeSpacing
import rikka.recyclerview.addItemSpacing
import rikka.recyclerview.fixEdgeEffect
import rikka.shizuku.Shizuku

abstract class HomeActivity : AppBarActivity() {

    private var networkStartInProgress = false
    private var networkStartCancellation: CancellationSignal? = null
    private var networkStartDialog: androidx.appcompat.app.AlertDialog? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        checkServerStatus()
        appsModel.load()
        invalidateOptionsMenu()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        // Pairing state is independent of the Shizuku Binder lifecycle.
        checkServerStatus()
        invalidateOptionsMenu()
    }

    private val homeModel by viewModels { HomeViewModel() }
    private val appsModel by appsViewModel()
    private val adapter by unsafeLazy {
        HomeAdapter(homeModel, appsModel) { isBatteryOptimizationRestricted() }
    }
    private val pairingPreferences by lazy { ShizukuSettings.getPreferences() }
    private val pairingPreferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AdbPairingState.KEY_PAIRED) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        adapter.updateData()
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val binding = HomeActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)

        homeModel.serviceStatus.observe(this) {
            adapter.updateData()
            invalidateOptionsMenu()

            if (it.status == Status.SUCCESS) {
                val status = it.data ?: return@observe
                if (status.isRunning && status.uid >= 0) {
                    ShizukuSettings.setLastLaunchMode(
                        if (status.uid == 0) {
                            ShizukuSettings.LaunchMethod.ROOT
                        } else {
                            ShizukuSettings.LaunchMethod.ADB
                        }
                    )
                }
            }
        }
        appsModel.grantedCount.observe(this) {
            if (it.status == Status.SUCCESS) {
                adapter.updateData()
            }
        }

        val recyclerView = binding.list
        recyclerView.adapter = adapter
        pairingPreferences.registerOnSharedPreferenceChangeListener(pairingPreferenceListener)
        recyclerView.fixEdgeEffect()
        recyclerView.addItemSpacing(top = 4f, bottom = 4f, unit = TypedValue.COMPLEX_UNIT_DIP)
        recyclerView.addEdgeSpacing(top = 4f, bottom = 4f, left = 16f, right = 16f, unit = TypedValue.COMPLEX_UNIT_DIP)

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
    }

    override fun onResume() {
        super.onResume()
        WirelessAdbUnpairAccessibilityService.onHostResumed(this)
        adapter.updateData()
        checkServerStatus()

        if (Shizuku.pingBinder()) {
            appsModel.load(onlyCount = true)
        }

        invalidateOptionsMenu()
    }

    private fun isBatteryOptimizationRestricted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val pm = getSystemService(PowerManager::class.java) ?: return false
        return !pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun checkServerStatus() {
        homeModel.reload()
    }

    override fun onDestroy() {
        networkStartCancellation?.cancel()
        networkStartDialog?.dismiss()
        networkStartCancellation = null
        networkStartDialog = null
        pairingPreferences.unregisterOnSharedPreferenceChangeListener(pairingPreferenceListener)
        super.onDestroy()
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    private fun startNetworkExperimental() {
        if (networkStartInProgress) return

        networkStartInProgress = true
        val signal = CancellationSignal()
        networkStartCancellation = signal

        try {
            val composition = ExtAppComposition.getInstance(this)
            composition.getAutostartController().onManualStartRequested()

            val operation = composition.getRuntime().getStartOperation()
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.experimental_network_start_title)
                .setMessage(R.string.experimental_network_start_progress)
                .setNegativeButton(android.R.string.cancel) { _, _ ->
                    signal.cancel()
                }
                .create()

            networkStartDialog = dialog
            dialog.setOnCancelListener { signal.cancel() }
            dialog.show()

            val job = lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        operation.execute(signal)
                    }
                    if (!isFinishing && !isDestroyed) {
                        showNetworkStartResult(result)
                    }
                } catch (e: CancellationException) {
                    signal.cancel()
                    throw e
                } catch (e: Throwable) {
                    if (!isFinishing && !isDestroyed) {
                        MaterialAlertDialogBuilder(this@HomeActivity)
                            .setTitle(R.string.experimental_network_start_title)
                            .setMessage(
                                getString(
                                    R.string.experimental_network_start_unexpected_error,
                                    e.message ?: e.javaClass.simpleName
                                )
                            )
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                } finally {
                    dialog.dismiss()
                    if (networkStartDialog === dialog) {
                        networkStartDialog = null
                    }
                    if (networkStartCancellation === signal) {
                        networkStartCancellation = null
                    }
                    networkStartInProgress = false
                }
            }

            job.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    signal.cancel()
                }
            }
        } catch (e: Throwable) {
            networkStartInProgress = false
            networkStartCancellation = null
            networkStartDialog?.dismiss()
            networkStartDialog = null

            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.experimental_network_start_title)
                .setMessage(
                    getString(
                        R.string.experimental_network_start_unexpected_error,
                        e.message ?: e.javaClass.simpleName
                    )
                )
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun showNetworkStartResult(result: StartResult) {
        ExtAppComposition.getInstance(this).getDiagnosticLog().log("NetworkStart", "Result: " + result.status)
        val message = when (result.status) {
            StartResult.Status.STARTED,
            StartResult.Status.ALREADY_RUNNING -> {
                checkServerStatus()
                return
            }

            StartResult.Status.RETRYABLE_FAILURE -> {
                val error = result.error
                getString(
                    R.string.experimental_network_start_retryable_error,
                    error.code,
                    error.message
                )
            }

            StartResult.Status.PERMANENT_FAILURE -> {
                val error = result.error
                getString(
                    R.string.experimental_network_start_permanent_error,
                    error.code,
                    error.message
                )
            }

            StartResult.Status.CANCELLED -> return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.experimental_network_start_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_about -> {
                val binding = AboutDialogBinding.inflate(LayoutInflater.from(this), null, false)
                binding.sourceCode.movementMethod = LinkMovementMethod.getInstance()
                binding.sourceCode.text = getString(
                    R.string.about_view_source_code,
                    "<b><a href=\"https://github.com/RikkaApps/Shizuku\">GitHub</a></b>"
                ).toHtml()
                binding.icon.setImageBitmap(
                    AppIconCache.getOrLoadBitmap(
                        this,
                        applicationInfo,
                        Process.myUid() / 100000,
                        resources.getDimensionPixelOffset(R.dimen.default_app_icon_size)
                    )
                )
                binding.versionName.text = packageManager.getPackageInfo(packageName, 0).versionName
                MaterialAlertDialogBuilder(this)
                    .setView(binding.root)
                    .show()
                true
            }
            R.id.action_network_start -> {
                startNetworkExperimental()
                true
            }
            R.id.action_diagnostics -> {
                startActivity(Intent(this, DiagnosticsActivity::class.java))
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
