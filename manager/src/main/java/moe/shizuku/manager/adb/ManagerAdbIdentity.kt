package moe.shizuku.manager.adb

import moe.shizuku.manager.ShizukuSettings

/**
 * Canonical Manager ADB identity.
 * Uses the existing Manager preferences and Android Keystore alias.
 */
object ManagerAdbIdentity {
    val key: AdbKey by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AdbKey(
            PreferenceAdbKeyStore(ShizukuSettings.getPreferences()),
            "shizuku"
        )
    }
}
