package moe.shizuku.manager.devhide

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import dev.dspaula.ext.app.ExtAppComposition
import moe.shizuku.manager.R

class DevhideRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != DevhideNotificationHelper.ACTION_RESTORE) return
        val controller = ExtAppComposition.getInstance(context).getDevhideController()
        val result = controller.restoreIfHidden("notification_restore")
        DevhideNotificationHelper.dismiss(context)
        val msg = if (result.isSuccess) {
            context.getString(R.string.devhide_restored_toast)
        } else {
            context.getString(R.string.devhide_action_failed, result.message ?: result.errorCode ?: "")
        }
        Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
    }
}
