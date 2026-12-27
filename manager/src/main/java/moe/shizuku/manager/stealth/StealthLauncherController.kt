package moe.shizuku.manager.stealth

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object StealthLauncherController {

    enum class Mode {
        NORMAL,
        DISGUISED,
        HIDDEN
    }

    private const val ALIAS_NORMAL = "moe.shizuku.manager.MainLauncherAlias"
    private const val ALIAS_STEALTH = "moe.shizuku.manager.StealthLauncherAlias"

    fun getCurrentMode(context: Context): Mode {
        val pm = context.packageManager
        val normalEnabled = isComponentEnabled(pm, ComponentName(context, ALIAS_NORMAL), defaultEnabled = true)
        val stealthEnabled = isComponentEnabled(pm, ComponentName(context, ALIAS_STEALTH), defaultEnabled = false)
        return when {
            stealthEnabled -> Mode.DISGUISED
            normalEnabled -> Mode.NORMAL
            else -> Mode.HIDDEN
        }
    }

    fun applyMode(context: Context, mode: Mode) {
        val pm = context.packageManager
        val normal = ComponentName(context, ALIAS_NORMAL)
        val stealth = ComponentName(context, ALIAS_STEALTH)
        val flags = PackageManager.DONT_KILL_APP

        when (mode) {
            Mode.NORMAL -> {
                pm.setComponentEnabledSetting(normal, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                pm.setComponentEnabledSetting(stealth, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
            }
            Mode.DISGUISED -> {
                pm.setComponentEnabledSetting(stealth, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                pm.setComponentEnabledSetting(normal, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
            }
            Mode.HIDDEN -> {
                pm.setComponentEnabledSetting(normal, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
                pm.setComponentEnabledSetting(stealth, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
            }
        }
    }

    private fun isComponentEnabled(
        pm: PackageManager,
        component: ComponentName,
        defaultEnabled: Boolean
    ): Boolean {
        return when (pm.getComponentEnabledSetting(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> defaultEnabled
        }
    }
}
