package moe.shizuku.manager.tile

import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi
import dev.dspaula.ext.app.ExtAppComposition
import dev.dspaula.ext.core.start.StartResult
import moe.shizuku.manager.MainActivity
import moe.shizuku.manager.R
import moe.shizuku.manager.home.ShizukuStopAction
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RequiresApi(Build.VERSION_CODES.N)
class ShizukuTileService : TileService() {

    companion object {
        private const val LOG_TAG = "QuickTile"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val starting = AtomicBoolean(false)
    private val activeSignal = AtomicReference<CancellationSignal?>(null)

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        mainHandler.post { updateTileState() }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        mainHandler.post { updateTileState() }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        Shizuku.addBinderReceivedListener(binderReceivedListener, mainHandler)
        Shizuku.addBinderDeadListener(binderDeadListener, mainHandler)
        updateTileState()
    }

    override fun onStopListening() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        super.onStopListening()
    }

    override fun onDestroy() {
        activeSignal.getAndSet(null)?.cancel()
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        unlockAndRun {
            handleTileClick()
        }
    }

    private fun handleTileClick() {
        if (starting.get()) {
            Toast.makeText(this, R.string.quick_tile_starting_toast, Toast.LENGTH_SHORT).show()
            return
        }

        if (Shizuku.pingBinder()) {
            val dialog = AlertDialog.Builder(this)
                .setTitle(R.string.quick_tile_stop_title)
                .setMessage(R.string.dialog_stop_message)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    ShizukuStopAction.stopNow(applicationContext, LOG_TAG)
                    updateTileState()
                }
                .setNeutralButton(R.string.quick_tile_open_app) { _, _ ->
                    openMainApp()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            runCatching { showDialog(dialog) }
        } else {
            val dialog = AlertDialog.Builder(this)
                .setTitle(R.string.quick_tile_start_title)
                .setMessage(R.string.quick_tile_start_message)
                .setPositiveButton(R.string.quick_tile_start_confirm) { _, _ ->
                    startFromTile()
                }
                .setNeutralButton(R.string.quick_tile_open_app) { _, _ ->
                    openMainApp()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            runCatching { showDialog(dialog) }
        }
    }

    private fun startFromTile() {
        if (!starting.compareAndSet(false, true)) {
            return
        }

        val composition = ExtAppComposition.getInstance(applicationContext)
        val diagnosticLog = composition.getDiagnosticLog()
        diagnosticLog.log(LOG_TAG, "Start requested from Quick Settings tile.")
        updateTileState()

        val signal = CancellationSignal()
        activeSignal.set(signal)

        executor.execute {
            val result = try {
                composition.getRuntime().getStartOperation().execute(signal)
            } catch (t: Throwable) {
                diagnosticLog.log(
                    LOG_TAG,
                    "Unexpected start error: ${t.message ?: t.javaClass.simpleName}"
                )
                null
            } finally {
                activeSignal.compareAndSet(signal, null)
                starting.set(false)
            }

            mainHandler.post {
                updateTileState()
                when {
                    result == null -> {
                        Toast.makeText(
                            applicationContext,
                            R.string.quick_tile_start_failed_generic,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    result.status == StartResult.Status.STARTED ||
                        result.status == StartResult.Status.ALREADY_RUNNING -> {
                        diagnosticLog.log(LOG_TAG, "Start completed: ${result.status}")
                        Toast.makeText(
                            applicationContext,
                            R.string.experimental_network_start_started,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    result.status == StartResult.Status.CANCELLED -> Unit
                    else -> {
                        val err = result.error
                        diagnosticLog.log(
                            LOG_TAG,
                            "Start failed (${err?.code ?: result.status}): ${err?.message ?: ""}"
                        )
                        Toast.makeText(
                            applicationContext,
                            getString(
                                R.string.quick_tile_start_failed,
                                err?.message ?: result.status.name
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val isStarting = starting.get()
        val running = Shizuku.pingBinder()

        tile.icon = Icon.createWithResource(this, R.drawable.ic_system_icon)
        tile.label = getString(R.string.quick_tile_label)

        when {
            isStarting -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.quick_tile_subtitle_starting)
                }
            }
            running -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
                    tile.subtitle = if (uid >= 0) {
                        getString(R.string.quick_tile_subtitle_running_uid, uid)
                    } else {
                        getString(R.string.quick_tile_subtitle_running)
                    }
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.quick_tile_subtitle_stopped)
                }
            }
        }

        tile.updateTile()
    }
}
