package moe.shizuku.manager.home

import android.content.Context
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.dspaula.ext.app.ExtAppComposition
import moe.shizuku.manager.R
import rikka.shizuku.Shizuku

/**
 * Shared manual-stop flow for the home card, options menu, and Quick Settings tile.
 */
object ShizukuStopAction {

    private const val TAG = "ShizukuStopAction"

    fun show(context: Context) {
        if (!Shizuku.pingBinder()) return

        MaterialAlertDialogBuilder(context)
            .setMessage(R.string.dialog_stop_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                stopNow(context, TAG)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun stopNow(context: Context, sourceTag: String = TAG): Boolean {
        if (!Shizuku.pingBinder()) return false

        val appContext = context.applicationContext ?: context
        val composition = ExtAppComposition.getInstance(appContext)
        val controller = composition.getAutostartController()
        val diagnosticLog = composition.getDiagnosticLog()

        try {
            // Persist suppression before asking the running server to exit.
            controller.onManualStop(System.currentTimeMillis())
            diagnosticLog.log(sourceTag, "Manual stop requested by user.")
        } catch (e: Throwable) {
            Log.e(TAG, "Could not record the manual-stop request", e)
            return false
        }

        try {
            Shizuku.exit()
            return true
        } catch (e: Throwable) {
            // Roll back only the manual-stop marker after a synchronous failure.
            try {
                controller.onManualStopRequestFailed()
            } catch (rollbackError: Throwable) {
                e.addSuppressed(rollbackError)
            }
            diagnosticLog.log(
                sourceTag,
                "Shizuku exit request failed: ${e.message ?: e.javaClass.simpleName}"
            )
            Log.e(TAG, "Shizuku exit request failed", e)
            return false
        }
    }
}
