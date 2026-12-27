package moe.shizuku.manager.devhide

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.dspaula.ext.app.ExtAppComposition
import moe.shizuku.manager.R
import moe.shizuku.manager.app.AppBarActivity
import moe.shizuku.manager.databinding.ActivityDevhideBinding
import moe.shizuku.manager.utils.ShizukuSystemApis
import moe.shizuku.manager.utils.UserHandleCompat
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class DevhideActivity : AppBarActivity() {

    private data class AppEntry(
        val packageName: String,
        val label: String
    )

    private lateinit var binding: ActivityDevhideBinding
    private var allApps: List<AppEntry> = emptyList()
    private var filteredApps: List<AppEntry> = emptyList()
    private var query: String = ""
    private val appAdapter = AppListAdapter()

    private val hideAdbListener = CompoundButton.OnCheckedChangeListener { _, isChecked ->
        val prefs = ExtAppComposition.getInstance(this).getDevhidePreferences()
        if (isChecked) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.devhide_switch_adb)
                .setMessage(R.string.devhide_adb_warning_message)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    prefs.setHideAdbEnabled(true)
                    renderStatus()
                }
                .setNegativeButton(android.R.string.cancel) { _, _ ->
                    setHideAdbCheckedSilently(false)
                }
                .setOnCancelListener {
                    setHideAdbCheckedSilently(false)
                }
                .show()
        } else {
            prefs.setHideAdbEnabled(false)
            renderStatus()
        }
    }

    private val autoWatchListener = CompoundButton.OnCheckedChangeListener { _, isChecked ->
        val prefs = ExtAppComposition.getInstance(this).getDevhidePreferences()
        if (!isChecked) {
            prefs.setAutoWatchEnabled(false)
            renderStatus()
            return@OnCheckedChangeListener
        }
        if (!isWatcherAccessibilityEnabled()) {
            setAutoWatchCheckedSilently(false)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.devhide_switch_auto_watch)
                .setMessage(R.string.devhide_accessibility_disclosure)
                .setPositiveButton(R.string.devhide_open_accessibility) { _, _ ->
                    prefs.setAutoWatchEnabled(true)
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } else {
            prefs.setAutoWatchEnabled(true)
            renderStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityDevhideBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.devhide_title)

        val composition = ExtAppComposition.getInstance(this)
        val prefs = composition.getDevhidePreferences()
        val controller = composition.getDevhideController()

        binding.switchHideDev.isChecked = prefs.isHideDevOptionsEnabled()
        binding.switchHideDev.setOnCheckedChangeListener { _, isChecked ->
            prefs.setHideDevOptionsEnabled(isChecked)
        }

        setHideAdbCheckedSilently(prefs.isHideAdbEnabled())
        setAutoWatchCheckedSilently(prefs.isAutoWatchEnabled() && isWatcherAccessibilityEnabled())

        binding.grantPermissionButton.setOnClickListener {
            grantWriteSecureSettingsViaShizuku()
        }

        binding.togglePauseButton.setOnClickListener {
            if (controller.isHidden()) {
                val res = controller.restoreIfHidden("manual_button")
                if (res.isSuccess) {
                    DevhideNotificationHelper.dismiss(this)
                    Toast.makeText(this, R.string.devhide_restored_toast, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        getString(R.string.devhide_action_failed, res.message ?: res.errorCode ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                val res = controller.hideForPackage("manual")
                if (res.isSuccess) {
                    if (res.isChanged) {
                        DevhideNotificationHelper.showHiddenNotification(this, getString(R.string.devhide_manual_label))
                    }
                    Toast.makeText(this, R.string.devhide_paused_toast, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        getString(R.string.devhide_action_failed, res.message ?: res.errorCode ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            renderStatus()
        }

        binding.appsRecycler.layoutManager = LinearLayoutManager(this)
        binding.appsRecycler.adapter = appAdapter

        binding.searchAppsInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
        })

        loadLaunchableApps()
    }

    override fun onResume() {
        super.onResume()
        val composition = ExtAppComposition.getInstance(this)
        val prefs = composition.getDevhidePreferences()
        val a11yEnabled = isWatcherAccessibilityEnabled()
        if (prefs.isAutoWatchEnabled() && !a11yEnabled) {
            prefs.setAutoWatchEnabled(false)
        }
        setHideAdbCheckedSilently(prefs.isHideAdbEnabled())
        setAutoWatchCheckedSilently(prefs.isAutoWatchEnabled() && a11yEnabled)
        composition.getDevhideController().reconcileStaleSnapshot()
        if (!composition.getDevhideController().isHidden()) {
            DevhideNotificationHelper.dismiss(this)
        }
        renderStatus()
    }

    private fun setHideAdbCheckedSilently(checked: Boolean) {
        binding.switchHideAdb.setOnCheckedChangeListener(null)
        binding.switchHideAdb.isChecked = checked
        binding.switchHideAdb.setOnCheckedChangeListener(hideAdbListener)
    }

    private fun setAutoWatchCheckedSilently(checked: Boolean) {
        binding.switchAutoWatch.setOnCheckedChangeListener(null)
        binding.switchAutoWatch.isChecked = checked
        binding.switchAutoWatch.setOnCheckedChangeListener(autoWatchListener)
    }

    private fun renderStatus() {
        val composition = ExtAppComposition.getInstance(this)
        val controller = composition.getDevhideController()
        val prefs = composition.getDevhidePreferences()
        val hasPerm = controller.hasPermission()
        val hidden = controller.isHidden()
        val watcherOn = prefs.isAutoWatchEnabled() && isWatcherAccessibilityEnabled()

        binding.grantPermissionButton.visibility = if (hasPerm) View.GONE else View.VISIBLE
        binding.togglePauseButton.setText(
            if (hidden) R.string.devhide_restore_now else R.string.devhide_pause_now
        )

        binding.statusText.text = buildString {
            append(getString(R.string.devhide_status_perm))
            append(": ")
            append(if (hasPerm) getString(R.string.devhide_perm_ok) else getString(R.string.devhide_perm_missing))
            appendLine()
            append(getString(R.string.devhide_status_state))
            append(": ")
            if (hidden) {
                append(getString(R.string.devhide_state_hidden, prefs.getHiddenForPackage() ?: ""))
            } else {
                append(getString(R.string.devhide_state_normal))
            }
            appendLine()
            append(getString(R.string.devhide_status_watcher))
            append(": ")
            append(if (watcherOn) "ON" else "OFF")
            if (prefs.isHideAdbEnabled()) {
                appendLine()
                append(getString(R.string.devhide_adb_active_note))
            }
        }
    }

    private fun grantWriteSecureSettingsViaShizuku() {
        if (!Shizuku.pingBinder()) {
            Toast.makeText(this, R.string.devhide_need_shizuku_running, Toast.LENGTH_LONG).show()
            return
        }
        val executor = Executors.newSingleThreadExecutor()
        executor.execute {
            val error = runCatching {
                ShizukuSystemApis.grantRuntimePermission(
                    packageName,
                    Manifest.permission.WRITE_SECURE_SETTINGS,
                    UserHandleCompat.myUserId()
                )
            }.exceptionOrNull()
            executor.shutdown()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error == null && ExtAppComposition.getInstance(this).getDevhideController().hasPermission()) {
                    Toast.makeText(this, R.string.devhide_perm_granted_toast, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        getString(R.string.devhide_action_failed, error?.message ?: "Denied"),
                        Toast.LENGTH_LONG
                    ).show()
                }
                renderStatus()
            }
        }
    }

    private fun loadLaunchableApps() {
        val executor = Executors.newSingleThreadExecutor()
        executor.execute {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            val seen = HashSet<String>()
            val items = ArrayList<AppEntry>()
            for (ri in resolved) {
                val ai: ApplicationInfo = ri.activityInfo?.applicationInfo ?: continue
                if (ai.packageName == packageName || !seen.add(ai.packageName)) continue
                items.add(AppEntry(ai.packageName, ai.loadLabel(pm).toString()))
            }
            items.sortBy { it.label.lowercase() }
            executor.shutdown()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allApps = items
                applyFilter()
            }
        }
    }

    private fun applyFilter() {
        val q = query
        val targets = ExtAppComposition.getInstance(this).getDevhidePreferences().getTargetPackages()
        val list = if (q.isEmpty()) {
            allApps
        } else {
            allApps.filter {
                it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
            }
        }
        filteredApps = list.sortedWith(compareByDescending<AppEntry> { it.packageName in targets }.thenBy { it.label.lowercase() })
        appAdapter.notifyDataSetChanged()
    }

    private fun isWatcherAccessibilityEnabled(): Boolean {
        val raw = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val expected = ComponentName(this, DevhideAccessibilityService::class.java).flattenToString()
        val shortExpected = ComponentName(this, DevhideAccessibilityService::class.java).flattenToShortString()
        return raw.split(':').any {
            it.equals(expected, ignoreCase = true) || it.equals(shortExpected, ignoreCase = true)
        }
    }

    private inner class AppListAdapter : RecyclerView.Adapter<AppViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_devhide_app, parent, false)
            return AppViewHolder(view)
        }

        override fun getItemCount(): Int = filteredApps.size

        override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
            holder.bind(filteredApps[position])
        }
    }

    private inner class AppViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val checkBox: CheckBox = view.findViewById(R.id.app_checkbox)
        private val labelView: TextView = view.findViewById(R.id.app_label)
        private val pkgView: TextView = view.findViewById(R.id.app_package)
        private val launchBtn: MaterialButton = view.findViewById(R.id.app_launch_button)

        fun bind(entry: AppEntry) {
            val prefs = ExtAppComposition.getInstance(itemView.context).getDevhidePreferences()
            val controller = ExtAppComposition.getInstance(itemView.context).getDevhideController()

            labelView.text = entry.label
            pkgView.text = entry.packageName

            checkBox.setOnCheckedChangeListener(null)
            checkBox.isChecked = entry.packageName in prefs.getTargetPackages()
            checkBox.setOnCheckedChangeListener { _, isChecked ->
                val updated = HashSet(prefs.getTargetPackages())
                if (isChecked) updated.add(entry.packageName) else updated.remove(entry.packageName)
                prefs.setTargetPackages(updated)
            }

            launchBtn.setOnClickListener {
                val launchIntent = packageManager.getLaunchIntentForPackage(entry.packageName)
                if (launchIntent == null) {
                    Toast.makeText(itemView.context, R.string.devhide_launch_unavailable, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val res = controller.hideForPackage(entry.packageName)
                if (!res.isSuccess) {
                    Toast.makeText(
                        itemView.context,
                        getString(R.string.devhide_action_failed, res.message ?: res.errorCode ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                    renderStatus()
                    return@setOnClickListener
                }
                if (res.isChanged) {
                    DevhideNotificationHelper.showHiddenNotification(itemView.context, entry.label)
                }
                renderStatus()
                startActivity(launchIntent)
            }
        }
    }
}
