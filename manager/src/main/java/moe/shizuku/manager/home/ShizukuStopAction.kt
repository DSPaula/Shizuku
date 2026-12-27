package moe.shizuku.manager.home

import android.content.Context
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.dspaula.ext.app.ExtAppComposition
import moe.shizuku.manager.R
import moe.shizuku.manager.adb.AdbPairingState
import rikka.shizuku.Shizuku

/**
 * Shared manual-stop flow for the home card and the options menu.
 */
object ShizukuStopAction {

    private const val TAG = "ShizukuStopAction"

    fun show(context: Context) {
        if (!Shizuku.pingBinder()) return

        MaterialAlertDialogBuilder(context)
            .setMessage(R.string.dialog_stop_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                stop(context)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun stop(context: Context) {
        val composition = ExtAppComposition.getInstance(context)
        val controller = composition.getAutostartController()
        val diagnosticLog = composition.getDiagnosticLog()

        try {
            // Persist suppression before asking the running server to exit.
            controller.onManualStop(System.currentTimeMillis())
            diagnosticLog.log(TAG, "Manual stop requested by user.")
        } catch (e: Throwable) {
            Log.e(TAG, "Could not record the manual-stop request", e)
            return
        }

        try {
            Shizuku.exit()
        } catch (e: Throwable) {
            // Roll back only the manual-stop marker after a synchronous failure.
            try {
                controller.onManualStopRequestFailed()
            } catch (rollbackError: Throwable) {
                e.addSuppressed(rollbackError)
            }
            diagnosticLog.log(TAG, "Shizuku exit request failed: ${e.message ?: e.javaClass.simpleName}")
            Log.e(TAG, "Shizuku exit request failed", e)
            return
        }

    }
}
