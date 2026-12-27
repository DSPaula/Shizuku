package moe.shizuku.manager.utils

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

object BatteryOptimizationHelper {

    fun isIgnoring(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    @SuppressLint("BatteryLife")
    fun openUnrestrictedSettings(context: Context, preferDirectDialogWhenRestricted: Boolean = true) {
        val packageUri = Uri.fromParts("package", context.packageName, null)

        if (preferDirectDialogWhenRestricted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !isIgnoring(context)
        ) {
            val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = packageUri
            }
            if (runCatching { context.startActivity(directIntent) }.isSuccess) {
                return
            }
        }

        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = packageUri
        }
        val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

        runCatching {
            context.startActivity(appDetailsIntent)
        }.recoverCatching {
            context.startActivity(batteryListIntent)
        }
    }
}
