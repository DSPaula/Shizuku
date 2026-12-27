package moe.shizuku.manager.devhide

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import moe.shizuku.manager.R

object DevhideNotificationHelper {

    private const val CHANNEL_ID = "devhide_status"
    private const val NOTIFICATION_ID = 4102
    const val ACTION_RESTORE = "moe.shizuku.privileged.api.action.RESTORE_DEV_SETTINGS"

    fun showHiddenNotification(context: Context, targetLabel: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(context, nm)

        val restoreIntent = Intent(context, DevhideRestoreReceiver::class.java).apply {
            action = ACTION_RESTORE
        }
        val restorePendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            restoreIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openIntent = Intent(context, DevhideActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_system_icon)
            .setContentTitle(context.getString(R.string.devhide_notif_title))
            .setContentText(context.getString(R.string.devhide_notif_text, targetLabel))
            .setOngoing(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                0,
                context.getString(R.string.devhide_restore_now),
                restorePendingIntent
            )
            .build()

        nm.notify(NOTIFICATION_ID, notification)
    }

    fun dismiss(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.devhide_notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }
}
