package moe.shizuku.manager.devhide

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import dev.dspaula.ext.app.ExtAppComposition

/**
 * Optional, opt-in watcher that hides selected Developer/ADB globals when
 * entering user-selected target apps and restores them upon genuinely leaving.
 * Ignores transient system/OEM biometric/autofill overlays and debounces exit
 * so banking flows (Custom Tabs, Play Integrity, OEM prompts) don't flicker.
 */
class DevhideAccessibilityService : AccessibilityService() {

    companion object {
        private const val EXPLICIT_EXIT_DELAY_MS = 350L
        private const val LEAVE_GRACE_DELAY_MS = 1800L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingRestoreRunnable: Runnable? = null

    private val transientSystemPackages = setOf(
        "com.android.systemui",
        "android",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.credentialmanager",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.samsung.android.biometrics.app.setting",
        "com.samsung.android.authfw",
        "com.samsung.android.samsungpassautofill",
        "com.miui.securitycenter",
        "com.miui.face",
        "com.coloros.safecenter",
        "com.oplus.safecenter",
        "com.vivo.fingerprint"
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty()) {
            return
        }

        val composition = ExtAppComposition.getInstance(applicationContext)
        val prefs = composition.getDevhidePreferences()
        if (!prefs.isAutoWatchEnabled()) {
            cancelPendingRestore()
            return
        }

        val controller = composition.getDevhideController()
        val targets = prefs.getTargetPackages()

        if (pkg in targets) {
            cancelPendingRestore()
            val result = controller.hideForPackage(pkg)
            if (result.isSuccess && result.isChanged) {
                DevhideNotificationHelper.showHiddenNotification(applicationContext, pkg)
            }
            return
        }

        if (!controller.isHidden()) {
            return
        }

        if (isExplicitExitPackage(pkg)) {
            scheduleRestore("left_target_to_$pkg", EXPLICIT_EXIT_DELAY_MS)
            return
        }

        if (isSystemOverlayOrAuthPackage(pkg, event)) {
            return
        }

        scheduleRestore("left_target_to_$pkg", LEAVE_GRACE_DELAY_MS)
    }

    override fun onInterrupt() {
        cancelPendingRestore()
    }

    override fun onDestroy() {
        cancelPendingRestore()
        super.onDestroy()
    }

    private fun scheduleRestore(reason: String, delayMs: Long) {
        cancelPendingRestore()
        val runnable = Runnable {
            pendingRestoreRunnable = null
            val composition = ExtAppComposition.getInstance(applicationContext)
            val prefs = composition.getDevhidePreferences()
            if (!prefs.isAutoWatchEnabled()) return@Runnable
            val controller = composition.getDevhideController()
            if (!controller.isHidden()) return@Runnable
            val result = controller.restoreIfHidden(reason)
            if (result.isSuccess) {
                DevhideNotificationHelper.dismiss(applicationContext)
            }
        }
        pendingRestoreRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingRestore() {
        pendingRestoreRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestoreRunnable = null
    }

    private fun isExplicitExitPackage(pkg: String): Boolean {
        if (pkg == applicationContext.packageName || pkg == "com.android.settings") {
            return true
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePackages = packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
        return homePackages.any { it.activityInfo?.packageName == pkg }
    }

    private fun isSystemOverlayOrAuthPackage(pkg: String, event: AccessibilityEvent): Boolean {
        if (pkg in transientSystemPackages || isInputMethodPackage(pkg)) {
            return true
        }
        return runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            val isSystem = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            if (!isSystem) return@runCatching false
            if (!event.isFullScreen) return@runCatching true
            packageManager.getLaunchIntentForPackage(pkg) == null
        }.getOrDefault(false)
    }

    private fun isInputMethodPackage(pkg: String): Boolean {
        val imm = getSystemService(InputMethodManager::class.java) ?: return false
        return imm.enabledInputMethodList.any { it.packageName == pkg }
    }
}
