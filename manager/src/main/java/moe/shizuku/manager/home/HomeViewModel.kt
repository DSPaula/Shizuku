package moe.shizuku.manager.home

import android.content.pm.PackageManager
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.shizuku.manager.BuildConfig
import moe.shizuku.manager.Manifest
import moe.shizuku.manager.model.ServiceStatus
import moe.shizuku.manager.utils.Logger.LOGGER
import moe.shizuku.manager.utils.ShizukuSystemApis
import rikka.lifecycle.Resource
import rikka.shizuku.Shizuku

class HomeViewModel : ViewModel() {

    private val _serviceStatus = MutableLiveData<Resource<ServiceStatus>>()
    val serviceStatus = _serviceStatus as LiveData<Resource<ServiceStatus>>

    /*
     * A Binder callback and a successful start can request refreshes close
     * together. Only the newest request may publish its result.
     */
    private val reloadGeneration = AtomicLong(0L)

    private fun load(): ServiceStatus {
        if (!Shizuku.pingBinder()) {
            return ServiceStatus()
        }

        val uid = try {
            Shizuku.getUid()
        } catch (tr: Throwable) {
            LOGGER.w(tr, "getUid")
            -1
        }

        val apiVersion = try {
            Shizuku.getVersion()
        } catch (tr: Throwable) {
            LOGGER.w(tr, "getVersion")
            -1
        }

        val patchVersion = try {
            Shizuku.getServerPatchVersion().let {
                if (it < 0) 0 else it
            }
        } catch (tr: Throwable) {
            LOGGER.w(tr, "getServerPatchVersion")
            0
        }

        val seContext = if (apiVersion >= 6) {
            try {
                Shizuku.getSELinuxContext()
            } catch (tr: Throwable) {
                LOGGER.w(tr, "getSELinuxContext")
                null
            }
        } else null

        val permissionTest = try {
            Shizuku.checkRemotePermission(
                "android.permission.GRANT_RUNTIME_PERMISSIONS"
            ) == PackageManager.PERMISSION_GRANTED
        } catch (tr: Throwable) {
            LOGGER.w(tr, "checkRemotePermission")
            false
        }

        /*
         * This remote system API check is diagnostic. Its failure must not
         * hide a live Shizuku Binder from the home screen.
         */
        try {
            ShizukuSystemApis.checkPermission(
                Manifest.permission.API_V23,
                BuildConfig.APPLICATION_ID,
                0
            )
        } catch (tr: Throwable) {
            LOGGER.w(tr, "checkPermission")
        }

        // The Binder may have died while the metadata was being collected.
        return if (Shizuku.pingBinder()) {
            ServiceStatus(uid, apiVersion, patchVersion, seContext, permissionTest)
        } else {
            ServiceStatus()
        }
    }

    fun reload() {
        val generation = reloadGeneration.incrementAndGet()

        viewModelScope.launch(Dispatchers.IO) {
            val status = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                LOGGER.w(e, "loadServiceStatus")

                /*
                 * Preserve the live-server state even if a supplementary
                 * metadata request unexpectedly fails.
                 */
                if (Shizuku.pingBinder()) {
                    val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
                    ServiceStatus(uid)
                } else {
                    ServiceStatus()
                }
            }

            if (generation == reloadGeneration.get()) {
                _serviceStatus.postValue(Resource.success(status))
            }
        }
    }
}
