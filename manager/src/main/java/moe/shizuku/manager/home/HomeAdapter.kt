package moe.shizuku.manager.home

import android.os.Build
import moe.shizuku.manager.adb.AdbPairingState
import moe.shizuku.manager.management.AppsViewModel
import moe.shizuku.manager.utils.EnvironmentUtils
import moe.shizuku.manager.utils.UserHandleCompat
import rikka.recyclerview.IdBasedRecyclerViewAdapter
import rikka.recyclerview.IndexCreatorPool
import rikka.lifecycle.Status
import rikka.shizuku.Shizuku

class HomeAdapter(
    private val homeModel: HomeViewModel,
    private val appsModel: AppsViewModel,
    private val isBatteryOptimizationRestricted: () -> Boolean = { false }
) :
    IdBasedRecyclerViewAdapter(ArrayList()) {

    init {
        updateData()
        setHasStableIds(true)
    }

    companion object {

        private const val ID_STATUS = 0L
        private const val ID_APPS = 1L
        private const val ID_TERMINAL = 2L
        private const val ID_START_ROOT = 3L
        private const val ID_START_WADB = 4L
        private const val ID_START_ADB = 5L
        private const val ID_LEARN_MORE = 6L
        private const val ID_ADB_PERMISSION_LIMITED = 7L
        private const val ID_BATTERY_OPTIMIZATION = 8L
    }

    override fun onCreateCreatorPool(): IndexCreatorPool {
        return IndexCreatorPool()
    }

    fun updateData() {
        val result = homeModel.serviceStatus.value
        val status = if (result?.status == Status.SUCCESS) result.data else null

        clear()
        if (status == null) {
            notifyDataSetChanged()
            return
        }

        val grantedCount = appsModel.grantedCount.value?.data ?: 0
        val adbPermission = status.permission
        val running = status.isRunning
        val isPrimaryUser = UserHandleCompat.myUserId() == 0

        addItem(ServerStatusViewHolder.CREATOR, status, ID_STATUS)

        if (isBatteryOptimizationRestricted()) {
            addItem(BatteryOptimizationViewHolder.CREATOR, null, ID_BATTERY_OPTIMIZATION)
        }

        if (adbPermission) {
            addItem(ManageAppsViewHolder.CREATOR, status to grantedCount, ID_APPS)
            addItem(TerminalViewHolder.CREATOR, status, ID_TERMINAL)
        }

        if (running && !adbPermission) {
            addItem(AdbPermissionLimitedViewHolder.CREATOR, status, ID_ADB_PERMISSION_LIMITED)
        }

        if (isPrimaryUser) {
            val wirelessAdbAvailable =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ||
                    EnvironmentUtils.getAdbTcpPort() > 0

            // Keep this card visible while running so its main button can stop Shizuku.
            if (running || wirelessAdbAvailable) {
                addItem(
                    StartWirelessAdbViewHolder.CREATOR,
                    WirelessAdbUiState(running, AdbPairingState.isPaired()),
                    ID_START_WADB
                )
            }

            if (!running) {
                val root = EnvironmentUtils.isRooted()

                if (root) {
                    addItem(StartRootViewHolder.CREATOR, false, ID_START_ROOT)
                }

                addItem(StartAdbViewHolder.CREATOR, null, ID_START_ADB)

                if (!root) {
                    addItem(StartRootViewHolder.CREATOR, false, ID_START_ROOT)
                }
            }
        }

        addItem(LearnMoreViewHolder.CREATOR, null, ID_LEARN_MORE)
        notifyDataSetChanged()
    }
}
