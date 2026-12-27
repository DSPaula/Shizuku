package moe.shizuku.manager.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Bundle
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.*
import androidx.recyclerview.widget.RecyclerView
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.dspaula.ext.features.updater.ReleaseInfo
import dev.dspaula.ext.features.updater.SharedPreferencesUpdaterPreferences
import moe.shizuku.manager.BuildConfig
import dev.dspaula.ext.app.ExtAppComposition
import moe.shizuku.manager.utils.BatteryOptimizationHelper
import moe.shizuku.manager.utils.EnvironmentUtils
import java.util.concurrent.Executors
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.app.ThemeHelper
import moe.shizuku.manager.app.ThemeHelper.KEY_BLACK_NIGHT_THEME
import moe.shizuku.manager.app.ThemeHelper.KEY_USE_SYSTEM_COLOR
import moe.shizuku.manager.devhide.DevhideActivity
import moe.shizuku.manager.stealth.StealthLauncherController
import moe.shizuku.manager.diagnostics.DiagnosticsActivity
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.utils.CustomTabsHelper
import rikka.core.util.ResourceUtils
import rikka.material.app.LocaleDelegate
import rikka.recyclerview.addEdgeSpacing
import rikka.recyclerview.fixEdgeEffect
import rikka.shizuku.Shizuku
import rikka.shizuku.manager.ShizukuLocales
import rikka.widget.borderview.BorderRecyclerView
import java.util.*
import moe.shizuku.manager.ShizukuSettings.LANGUAGE as KEY_LANGUAGE
import moe.shizuku.manager.ShizukuSettings.NIGHT_MODE as KEY_NIGHT_MODE

class SettingsFragment : PreferenceFragmentCompat() {

    private lateinit var languagePreference: ListPreference
    private lateinit var nightModePreference: IntegerSimpleMenuPreference
    private lateinit var blackNightThemePreference: TwoStatePreference
    private lateinit var startOnBootPreference: TwoStatePreference
    private lateinit var watchdogPreference: TwoStatePreference
    private lateinit var tcpModePreference: TwoStatePreference
    private lateinit var activateTcpPortPreference: Preference
    private lateinit var updaterRepoPreference: Preference
    private lateinit var updaterPrereleasesPreference: TwoStatePreference
    private lateinit var updaterCheckNowPreference: Preference
    private lateinit var batteryOptimizationPreference: Preference
    private lateinit var openDiagnosticsPreference: Preference
    private lateinit var openDevhidePreference: Preference
    private lateinit var stealthModePreference: Preference
    private lateinit var startupPreference: PreferenceCategory
    private lateinit var translationPreference: Preference
    private lateinit var translationContributorsPreference: Preference
    private lateinit var useSystemColorPreference: TwoStatePreference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = requireContext()

        preferenceManager.setStorageDeviceProtected()
        preferenceManager.sharedPreferencesName = ShizukuSettings.NAME
        preferenceManager.sharedPreferencesMode = Context.MODE_PRIVATE
        setPreferencesFromResource(R.xml.settings, null)

        languagePreference = findPreference(KEY_LANGUAGE)!!
        nightModePreference = findPreference(KEY_NIGHT_MODE)!!
        blackNightThemePreference = findPreference(KEY_BLACK_NIGHT_THEME)!!
        startOnBootPreference = findPreference("autostart_enabled")!!
        watchdogPreference = findPreference("watchdog_enabled")!!
        tcpModePreference = findPreference("tcp_mode_enabled")!!
        activateTcpPortPreference = findPreference("activate_tcp_port")!!
        updaterRepoPreference = findPreference("updater_repo")!!
        updaterPrereleasesPreference = findPreference("updater_prereleases")!!
        updaterCheckNowPreference = findPreference("updater_check_now")!!
        batteryOptimizationPreference = findPreference("battery_optimization")!!
        openDiagnosticsPreference = findPreference("open_diagnostics")!!
        openDevhidePreference = findPreference("open_devhide")!!
        stealthModePreference = findPreference("stealth_mode")!!
        startupPreference = findPreference("startup")!!
        translationPreference = findPreference("translation")!!
        translationContributorsPreference = findPreference("translation_contributors")!!
        useSystemColorPreference = findPreference(KEY_USE_SYSTEM_COLOR)!!

        val composition = ExtAppComposition.getInstance(context)
        val autostartController = composition.getAutostartController()
        val watchdogController = composition.getWatchdogController()
        val networkPreferences = composition.getNetworkPreferences()
        val userManager = context.getSystemService(UserManager::class.java)

        startOnBootPreference.isChecked = autostartController.isAutostartEnabled()
        startOnBootPreference.onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { _: Preference?, newValue: Any ->
                if (newValue is Boolean) {
                    autostartController.setAutostartEnabled(newValue, userManager.isUserUnlocked)
                    true
                } else false
            }

        watchdogPreference.isChecked = watchdogController.isWatchdogEnabled()
        watchdogPreference.onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { _: Preference?, newValue: Any ->
                if (newValue is Boolean) {
                    watchdogController.setWatchdogEnabled(newValue, Shizuku.pingBinder())
                    true
                } else false
            }

        updateBatteryOptimizationSummary()
        batteryOptimizationPreference.setOnPreferenceClickListener {
            BatteryOptimizationHelper.openUnrestrictedSettings(context, preferDirectDialogWhenRestricted = true)
            true
        }

        tcpModePreference.isChecked = networkPreferences.isTcpModeEnabled()
        tcpModePreference.onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { _: Preference?, newValue: Any ->
                if (newValue is Boolean) {
                    networkPreferences.setTcpModeEnabled(newValue)
                    composition.getDiagnosticLog().log(
                        "TcpMode",
                        if (newValue) "Classic TCP mode enabled by user." else "Classic TCP mode disabled by user."
                    )
                    tcpModePreference.isChecked = newValue
                    updateTcpPreferencesSummary()
                    true
                } else false
            }

        updateTcpPreferencesSummary()
        activateTcpPortPreference.setOnPreferenceClickListener {
            showActivateTcpDialog()
            true
        }

        val updaterPreferences = composition.getUpdaterPreferences()
        updaterPrereleasesPreference.isChecked = updaterPreferences.isIncludePrereleases()
        updaterPrereleasesPreference.onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { _: Preference?, newValue: Any ->
                if (newValue is Boolean) {
                    updaterPreferences.setIncludePrereleases(newValue)
                    true
                } else false
            }
        updaterRepoPreference.setOnPreferenceClickListener {
            showUpdaterRepoDialog()
            true
        }
        updaterCheckNowPreference.setOnPreferenceClickListener {
            checkForUpdates()
            true
        }
        updateUpdaterPreferencesSummary()

        openDevhidePreference.setOnPreferenceClickListener {
            startActivity(Intent(context, DevhideActivity::class.java))
            true
        }

        updateStealthModeSummary()
        stealthModePreference.setOnPreferenceClickListener {
            showStealthModeDialog()
            true
        }

        openDiagnosticsPreference.setOnPreferenceClickListener {
            startActivity(Intent(context, DiagnosticsActivity::class.java))
            true
        }

        languagePreference.onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { _: Preference?, newValue: Any ->
                if (newValue is String) {
                    val locale: Locale = if ("SYSTEM" == newValue) {
                        LocaleDelegate.systemLocale
                    } else {
                        Locale.forLanguageTag(newValue)
                    }
                    LocaleDelegate.defaultLocale = locale
                    activity?.recreate()
                }
                true
            }

        setupLocalePreference()

        nightModePreference.value = ShizukuSettings.getNightMode()
        nightModePreference.onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { _: Preference?, value: Any? ->
                if (value is Int) {
                    if (ShizukuSettings.getNightMode() != value) {
                        AppCompatDelegate.setDefaultNightMode(value)
                        activity?.recreate()
                    }
                }
                true
            }
        if (ShizukuSettings.getNightMode() != AppCompatDelegate.MODE_NIGHT_NO) {
            blackNightThemePreference.isChecked = ThemeHelper.isBlackNightTheme(context)
            blackNightThemePreference.onPreferenceChangeListener =
                Preference.OnPreferenceChangeListener { _: Preference?, _: Any? ->
                    if (ResourceUtils.isNightMode(context.resources.configuration)) {
                        activity?.recreate()
                    }
                    true
                }
        } else {
            blackNightThemePreference.isVisible = false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            useSystemColorPreference.onPreferenceChangeListener =
                Preference.OnPreferenceChangeListener { _: Preference?, value: Any? ->
                    if (value is Boolean) {
                        if (ThemeHelper.isUsingSystemColor() != value) {
                            activity?.recreate()
                        }
                    }
                    true
                }
        } else {
            useSystemColorPreference.isVisible = false
        }

        translationPreference.summary =
            context.getString(R.string.settings_translation_summary, context.getString(R.string.app_name))
        translationPreference.setOnPreferenceClickListener {
            CustomTabsHelper.launchUrlOrCopy(context, context.getString(R.string.translation_url))
            true
        }

        val contributors = context.getString(R.string.translation_contributors).toHtml().toString()
        if (contributors.isNotBlank()) {
            translationContributorsPreference.summary = contributors
        } else {
            translationContributorsPreference.isVisible = false
        }
    }

    override fun onResume() {
        super.onResume()
        updateBatteryOptimizationSummary()
        updateTcpPreferencesSummary()
        updateUpdaterPreferencesSummary()
        updateStealthModeSummary()
    }

    private fun updateTcpPreferencesSummary() {
        val context = context ?: return
        val networkPreferences = ExtAppComposition.getInstance(context).getNetworkPreferences()
        val enabled = networkPreferences.isTcpModeEnabled()
        val savedPort = networkPreferences.getLastAuthenticatedTcpPort()
        val systemPort = EnvironmentUtils.getAdbTcpPort()

        tcpModePreference.isChecked = enabled
        tcpModePreference.summary = when {
            !enabled -> getString(R.string.settings_tcp_mode_summary_disabled)
            savedPort > 0 -> getString(R.string.settings_tcp_mode_summary_enabled_port, savedPort)
            else -> getString(R.string.settings_tcp_mode_summary_enabled_no_port)
        }

        activateTcpPortPreference.summary = if (savedPort > 0 || systemPort > 0) {
            val sysLabel = if (systemPort > 0) systemPort.toString() else "-"
            getString(R.string.settings_activate_tcp_port_summary_active, savedPort, sysLabel)
        } else {
            getString(R.string.settings_activate_tcp_port_summary_default)
        }
    }

    private fun showActivateTcpDialog() {
        val context = context ?: return
        val composition = ExtAppComposition.getInstance(context)
        val networkPreferences = composition.getNetworkPreferences()
        val savedPort = networkPreferences.getLastAuthenticatedTcpPort()
        val systemPort = EnvironmentUtils.getAdbTcpPort()
        val defaultPort = when {
            systemPort in 1..65535 -> systemPort
            savedPort in 1..65535 -> savedPort
            else -> 5555
        }

        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.tcp_activate_dialog_port_hint)
            setText(defaultPort.toString())
            setSelection(text.length)
        }
        val horizontalPadding = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 24f, resources.displayMetrics
        ).toInt()
        val container = FrameLayout(context).apply {
            setPadding(horizontalPadding, 8, horizontalPadding, 0)
            addView(input)
        }

        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.tcp_activate_dialog_title)
            .setMessage(R.string.tcp_activate_dialog_message)
            .setView(container)
            .setPositiveButton(R.string.tcp_activate_dialog_confirm) { _, _ ->
                val port = input.text.toString().trim().toIntOrNull()
                if (port == null || port !in 1..65535) {
                    Toast.makeText(context, R.string.tcp_activate_invalid_port, Toast.LENGTH_SHORT).show()
                } else {
                    runTcpActivation(port)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (savedPort > 0 || networkPreferences.isTcpModeEnabled()) {
            builder.setNeutralButton(R.string.tcp_activate_dialog_forget) { _, _ ->
                networkPreferences.clearLastAuthenticatedTcpPort()
                networkPreferences.setTcpModeEnabled(false)
                composition.getDiagnosticLog().log("TcpMode", "Saved TCP port cleared by user.")
                updateTcpPreferencesSummary()
                Toast.makeText(context, R.string.tcp_activate_forgotten, Toast.LENGTH_SHORT).show()
            }
        }

        builder.show()
    }

    private fun runTcpActivation(port: Int) {
        val context = context ?: return
        val composition = ExtAppComposition.getInstance(context)
        val signal = CancellationSignal()

        val progressDialog = MaterialAlertDialogBuilder(context)
            .setMessage(getString(R.string.tcp_activate_progress, port))
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                signal.cancel()
            }
            .setOnCancelListener {
                signal.cancel()
            }
            .show()

        val executor = Executors.newSingleThreadExecutor()
        executor.execute {
            val result = composition.getTcpModeActivator().activate(port, signal)
            executor.shutdown()
            activity?.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                if (progressDialog.isShowing) {
                    progressDialog.dismiss()
                }
                updateTcpPreferencesSummary()
                when {
                    result.isCancelled -> Unit
                    result.isSuccess -> {
                        val msg = if (result.isAlreadyListening) {
                            getString(R.string.tcp_activate_already_listening, result.port)
                        } else {
                            getString(R.string.tcp_activate_success, result.port)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.tcp_activate_dialog_title)
                            .setMessage(
                                getString(
                                    R.string.tcp_activate_failed,
                                    result.errorCode ?: "ERROR",
                                    result.message ?: ""
                                )
                            )
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                }
            }
        }
    }

    private fun updateBatteryOptimizationSummary() {
        val context = context ?: return
        val pm = context.getSystemService(PowerManager::class.java)
        val unrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        batteryOptimizationPreference.summary = getString(
            if (unrestricted) {
                R.string.settings_battery_optimization_unrestricted
            } else {
                R.string.settings_battery_optimization_restricted
            }
        )
    }

    override fun onCreateRecyclerView(
        inflater: LayoutInflater,
        parent: ViewGroup,
        savedInstanceState: Bundle?
    ): RecyclerView {
        val recyclerView = super.onCreateRecyclerView(inflater, parent, savedInstanceState) as BorderRecyclerView
        recyclerView.fixEdgeEffect()
        recyclerView.addEdgeSpacing(bottom = 8f, unit = TypedValue.COMPLEX_UNIT_DIP)

        val lp = recyclerView.layoutParams
        if (lp is FrameLayout.LayoutParams) {
            lp.rightMargin = recyclerView.context.resources.getDimension(R.dimen.rd_activity_horizontal_margin).toInt()
            lp.leftMargin = lp.rightMargin
        }

        return recyclerView
    }

    private fun updateUpdaterPreferencesSummary() {
        val context = context ?: return
        val prefs = ExtAppComposition.getInstance(context).getUpdaterPreferences()
        val slug = prefs.getRepositorySlug()
        updaterRepoPreference.summary = if (slug.isEmpty()) {
            getString(R.string.settings_updater_repo_unset)
        } else {
            slug
        }
        val lastTag = prefs.getLastAvailableTag()
        updaterCheckNowPreference.summary = if (lastTag.isNotEmpty()) {
            getString(R.string.settings_updater_check_summary_last, BuildConfig.VERSION_NAME, lastTag)
        } else {
            getString(R.string.settings_updater_check_summary_current, BuildConfig.VERSION_NAME)
        }
    }

    private fun showUpdaterRepoDialog() {
        val context = context ?: return
        val prefs = ExtAppComposition.getInstance(context).getUpdaterPreferences()
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            hint = getString(R.string.updater_repo_hint)
            setText(prefs.getRepositorySlug())
            setSelection(text.length)
        }
        val horizontalPadding = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 24f, resources.displayMetrics
        ).toInt()
        val container = FrameLayout(context).apply {
            setPadding(horizontalPadding, 8, horizontalPadding, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_updater_repo)
            .setMessage(R.string.updater_repo_dialog_message)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isNotEmpty() && !SharedPreferencesUpdaterPreferences.isValidRepositorySlug(raw)) {
                    Toast.makeText(context, R.string.updater_repo_invalid, Toast.LENGTH_SHORT).show()
                } else {
                    prefs.setRepositorySlug(raw)
                    updateUpdaterPreferencesSummary()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun checkForUpdates() {
        val context = context ?: return
        val composition = ExtAppComposition.getInstance(context)
        val prefs = composition.getUpdaterPreferences()
        val slug = prefs.getRepositorySlug()
        if (!SharedPreferencesUpdaterPreferences.isValidRepositorySlug(slug)) {
            showUpdaterRepoDialog()
            return
        }

        val signal = CancellationSignal()
        val progressDialog = MaterialAlertDialogBuilder(context)
            .setMessage(getString(R.string.updater_checking_progress, slug))
            .setNegativeButton(android.R.string.cancel) { _, _ -> signal.cancel() }
            .setOnCancelListener { signal.cancel() }
            .show()

        val executor = Executors.newSingleThreadExecutor()
        executor.execute {
            val result = composition.getGitHubReleaseClient().checkLatest(
                slug,
                BuildConfig.VERSION_NAME,
                prefs.isIncludePrereleases(),
                signal
            )
            executor.shutdown()
            activity?.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                if (progressDialog.isShowing) progressDialog.dismiss()
                if (result.isCancelled) return@runOnUiThread

                prefs.setLastCheckedAtMillis(System.currentTimeMillis())
                val release = result.release
                if (result.isSuccess && release != null) {
                    prefs.setLastAvailableTag(release.tagName)
                    updateUpdaterPreferencesSummary()
                    if (result.isUpdateAvailable) {
                        showUpdateAvailableDialog(release)
                    } else {
                        Toast.makeText(
                            context,
                            getString(R.string.updater_up_to_date, BuildConfig.VERSION_NAME),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.settings_updater_check_now)
                        .setMessage(
                            getString(
                                R.string.updater_check_failed,
                                result.errorCode ?: "ERROR",
                                result.errorMessage ?: ""
                            )
                        )
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
        }
    }

    private fun showUpdateAvailableDialog(release: ReleaseInfo) {
        val context = context ?: return
        val sizeMb = if (release.apkSizeBytes > 0) {
            String.format(Locale.ROOT, "%.1f MB", release.apkSizeBytes / (1024.0 * 1024.0))
        } else {
            "?"
        }
        val notes = release.body.ifBlank { getString(R.string.updater_no_changelog) }
        val message = getString(
            R.string.updater_available_message,
            release.tagName,
            release.apkName,
            sizeMb,
            notes
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.updater_available_title)
            .setMessage(message)
            .setPositiveButton(R.string.updater_download_install) { _, _ ->
                downloadAndInstallUpdate(release)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun downloadAndInstallUpdate(release: ReleaseInfo) {
        val context = context ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.updater_install_permission_title)
                .setMessage(R.string.updater_install_permission_message)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    startActivity(intent)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }

        val composition = ExtAppComposition.getInstance(context)
        val signal = CancellationSignal()
        val progressDialog = MaterialAlertDialogBuilder(context)
            .setMessage(getString(R.string.updater_downloading_progress, 0))
            .setNegativeButton(android.R.string.cancel) { _, _ -> signal.cancel() }
            .setOnCancelListener { signal.cancel() }
            .show()

        val executor = Executors.newSingleThreadExecutor()
        executor.execute {
            val result = composition.getApkDownloaderAndVerifier().downloadAndVerify(
                release,
                signal
            ) { downloaded, total ->
                if (total > 0) {
                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                    activity?.runOnUiThread {
                        if (isAdded && progressDialog.isShowing) {
                            progressDialog.setMessage(getString(R.string.updater_downloading_progress, pct))
                        }
                    }
                }
            }
            executor.shutdown()
            activity?.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                if (progressDialog.isShowing) progressDialog.dismiss()
                if (result.isCancelled) return@runOnUiThread

                val file = result.apkFile
                if (result.isSuccess && file != null) {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val installIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(installIntent)
                } else {
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.settings_updater_check_now)
                        .setMessage(
                            getString(
                                R.string.updater_download_failed,
                                result.errorCode ?: "ERROR",
                                result.errorMessage ?: ""
                            )
                        )
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
        }
    }


    private fun updateStealthModeSummary() {
        val context = context ?: return
        val mode = StealthLauncherController.getCurrentMode(context)
        stealthModePreference.summary = when (mode) {
            StealthLauncherController.Mode.NORMAL -> getString(R.string.stealth_summary_normal)
            StealthLauncherController.Mode.DISGUISED -> getString(R.string.stealth_summary_disguised)
            StealthLauncherController.Mode.HIDDEN -> getString(R.string.stealth_summary_hidden)
        }
    }

    private fun showStealthModeDialog() {
        val context = context ?: return
        val current = StealthLauncherController.getCurrentMode(context)
        val modes = arrayOf(
            StealthLauncherController.Mode.NORMAL,
            StealthLauncherController.Mode.DISGUISED,
            StealthLauncherController.Mode.HIDDEN
        )
        val labels = arrayOf(
            getString(R.string.stealth_mode_normal),
            getString(R.string.stealth_mode_disguised),
            getString(R.string.stealth_mode_hidden)
        )
        var selectedIndex = modes.indexOf(current).coerceAtLeast(0)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.stealth_dialog_title)
            .setSingleChoiceItems(labels, selectedIndex) { _, which ->
                selectedIndex = which
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val targetMode = modes[selectedIndex]
                if (targetMode == current) return@setPositiveButton
                if (targetMode == StealthLauncherController.Mode.HIDDEN) {
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.stealth_hidden_confirm_title)
                        .setMessage(R.string.stealth_hidden_confirm_message)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            StealthLauncherController.applyMode(context, targetMode)
                            updateStealthModeSummary()
                            Toast.makeText(context, R.string.stealth_applied_toast, Toast.LENGTH_LONG).show()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                } else {
                    StealthLauncherController.applyMode(context, targetMode)
                    updateStealthModeSummary()
                    Toast.makeText(context, R.string.stealth_applied_toast, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun setupLocalePreference() {
        val localeTags = ShizukuLocales.LOCALES
        val displayLocaleTags = ShizukuLocales.DISPLAY_LOCALES

        languagePreference.entries = displayLocaleTags
        languagePreference.entryValues = localeTags

        val currentLocaleTag = languagePreference.value
        val currentLocaleIndex = localeTags.indexOf(currentLocaleTag)
        val currentLocale = ShizukuSettings.getLocale()
        val localizedLocales = mutableListOf<CharSequence>()

        for ((index, displayLocale) in displayLocaleTags.withIndex()) {
            if (index == 0) {
                localizedLocales.add(getString(R.string.follow_system))
                continue
            }

            val locale = Locale.forLanguageTag(displayLocale.toString())
            val localeName = if (!TextUtils.isEmpty(locale.script))
                locale.getDisplayScript(locale)
            else
                locale.getDisplayName(locale)

            val localizedLocaleName = if (!TextUtils.isEmpty(locale.script))
                locale.getDisplayScript(currentLocale)
            else
                locale.getDisplayName(currentLocale)

            localizedLocales.add(
                if (index != currentLocaleIndex) {
                    "$localeName<br><small>$localizedLocaleName<small>".toHtml()
                } else {
                    localizedLocaleName
                }
            )
        }

        languagePreference.entries = localizedLocales.toTypedArray()

        languagePreference.summary = when {
            TextUtils.isEmpty(currentLocaleTag) || "SYSTEM" == currentLocaleTag -> {
                getString(R.string.follow_system)
            }
            currentLocaleIndex != -1 -> {
                val localizedLocale = localizedLocales[currentLocaleIndex]
                val newLineIndex = localizedLocale.indexOf('\n')
                if (newLineIndex == -1) {
                    localizedLocale.toString()
                } else {
                    localizedLocale.subSequence(0, newLineIndex).toString()
                }
            }
            else -> {
                ""
            }
        }
    }
}
