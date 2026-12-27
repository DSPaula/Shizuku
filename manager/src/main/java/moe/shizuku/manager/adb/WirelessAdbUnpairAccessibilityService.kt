package moe.shizuku.manager.adb

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer
import java.util.Locale

/**
 * Observes the native Android Wireless debugging Unlink and Link-sync flows.
 *
 * Unlink mode (requestNavigation):
 *   1. Scrolls Wireless debugging until paired device "shizuku" is found
 *      and opens its native Device details screen.
 *   2. If Wireless debugging reaches the end of its list and "shizuku" is
 *      confirmed absent across consecutive observations, clears the stale
 *      AdbPairingState.setPaired(false) so Unlink never stays stuck.
 *   3. Detects an explicit click on Forget while shizuku Device details is open.
 *   4. Confirms unpair via AdbPairingState.setPaired(false) ONLY after Forget was
 *      clicked AND "shizuku" has genuinely disappeared from Android's paired
 *      devices list.
 *   5. If the user presses Back or leaves without clicking Forget (or if Android
 *      failed to remove "shizuku"), preserves AdbPairingState.isPaired() == true.
 *
 * Link-sync mode (requestLinkSync):
 *   When Link opens Wireless debugging and "shizuku" is already present in
 *   the paired-devices list, restores AdbPairingState.setPaired(true) and stops
 *   the redundant AdbPairingService.
 */
class WirelessAdbUnpairAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    private val scan = object : Runnable {
        override fun run() {
            val context = this@WirelessAdbUnpairAccessibilityService
            val unpairRequested = isNavigationRequested(context)
            val linkSyncRequested = !unpairRequested && isLinkSyncRequested(context)
            if (!unpairRequested && !linkSyncRequested) return

            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val forgetWasClicked = preferences.getBoolean(FORGET_CLICKED, false)
            val root = runCatching { rootInActiveWindow }.getOrNull()
            val settingsWindow = root?.packageName?.toString() == SETTINGS_PACKAGE

            try {
                if (unpairRequested) {
                    if (root != null && settingsWindow) {
                        resetLeftSettingsAt(preferences)
                        runCatching {
                            inspectSettingsRootForUnpair(root)
                        }.onFailure { error ->
                            Log.w(TAG, "Unable to inspect Wireless debugging screen", error)
                        }
                    } else {
                        handleNonSettingsWindowForUnpair(context, preferences, forgetWasClicked)
                    }
                } else if (linkSyncRequested) {
                    if (root != null && settingsWindow) {
                        resetLinkSyncLeftSettingsAt(preferences)
                        runCatching {
                            inspectSettingsRootForLinkSync(root, preferences)
                        }.onFailure { error ->
                            Log.w(TAG, "Unable to inspect Wireless debugging for link sync", error)
                        }
                    } else {
                        handleNonSettingsWindowForLinkSync(context, preferences)
                    }
                }
            } finally {
                if (root != null) {
                    @Suppress("DEPRECATION")
                    root.recycle()
                }
            }

            if (isNavigationRequested(context) || isLinkSyncRequested(context)) {
                handler.removeCallbacks(this)
                handler.postDelayed(this, SCAN_INTERVAL_MS)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val unpairRequested = isNavigationRequested(this)
        val linkSyncRequested = !unpairRequested && isLinkSyncRequested(this)
        if (!unpairRequested && !linkSyncRequested) return

        val pkg = event.packageName?.toString()
        if (unpairRequested &&
            pkg == SETTINGS_PACKAGE &&
            event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        ) {
            recordForgetClickIfApplicable(event)
        }

        handler.removeCallbacks(scan)
        val delay = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            0L
        } else {
            EVENT_DEBOUNCE_MS
        }
        handler.postDelayed(scan, delay)
    }

    override fun onInterrupt() {
        handler.removeCallbacks(scan)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun handleNonSettingsWindowForUnpair(
        context: Context,
        preferences: SharedPreferences,
        forgetWasClicked: Boolean
    ) {
        val now = SystemClock.elapsedRealtime()
        if (forgetWasClicked) {
            AdbPairingState.setPaired(false)
            cancelNavigation(context)
            Log.i(TAG, "Confirmed shizuku unpair immediately after Forget click")
            return
        }

        val leftAt = preferences.getLong(LEFT_SETTINGS_AT, 0L)
        if (leftAt == 0L) {
            preferences.edit().putLong(LEFT_SETTINGS_AT, now).apply()
            return
        }

        if (now - leftAt >= LEFT_SETTINGS_CANCEL_MS) {
            Log.i(TAG, "User exited Settings without clicking Forget; pairing state unchanged")
            cancelNavigation(context)
        }
    }

    private fun handleNonSettingsWindowForLinkSync(
        context: Context,
        preferences: SharedPreferences
    ) {
        val now = SystemClock.elapsedRealtime()
        val leftAt = preferences.getLong(LINK_SYNC_LEFT_AT, 0L)
        if (leftAt == 0L) {
            preferences.edit().putLong(LINK_SYNC_LEFT_AT, now).apply()
            return
        }

        if (now - leftAt >= LINK_SYNC_NON_SETTINGS_TIMEOUT_MS) {
            cancelLinkSync(context)
        }
    }

    private fun inspectSettingsRootForLinkSync(
        root: AccessibilityNodeInfo,
        preferences: SharedPreferences
    ) {
        if (containsResourceId(root, PAIRING_CODE_VIEW_ID) || containsForgetButton(root)) {
            return
        }

        if (!isWirelessDebuggingScreen(root, preferences)) {
            return
        }

        if (!containsPairedDeviceTitle(root)) {
            return
        }

        if (isNavigationRequested(this)) return

        val wasPaired = AdbPairingState.isPaired()
        if (!wasPaired) {
            AdbPairingState.setPaired(true)
        }

        val stoppedService = runCatching {
            stopService(Intent(this, AdbPairingService::class.java))
        }.onFailure { error ->
            Log.w(TAG, "Unable to stop redundant AdbPairingService", error)
        }.getOrDefault(false)

        cancelLinkSync(this)

        Log.i(
            TAG,
            "Detected existing paired device shizuku in Wireless debugging; " +
                "pairing indicator synced (wasPaired=$wasPaired, stoppedService=$stoppedService)"
        )
    }

    private fun recordForgetClickIfApplicable(event: AccessibilityEvent) {
        if (!wereDetailsOpened(this)) {
            val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
            val detailsVisible = if (activeRoot != null) {
                try {
                    activeRoot.packageName?.toString() == SETTINGS_PACKAGE &&
                        isShizukuDeviceDetailsScreen(activeRoot)
                } finally {
                    @Suppress("DEPRECATION")
                    activeRoot.recycle()
                }
            } else {
                false
            }
            if (!detailsVisible) return
            markDetailsOpened(this)
        }

        val source = event.source
        val labels = mutableListOf<String>()
        event.text.forEach { it?.toString()?.let(labels::add) }

        val sourceId: String?
        try {
            sourceId = source?.viewIdResourceName
            if (source != null) {
                collectNodeLabels(source, labels, maxDepth = 3)
            }
        } finally {
            if (source != null) {
                @Suppress("DEPRECATION")
                source.recycle()
            }
        }

        val normalizedLabels = labels.map(::normalizeLabel).filter { it.isNotEmpty() }
        if (normalizedLabels.any { it in CANCEL_LABELS }) {
            return
        }

        val hasForgetLabel = normalizedLabels.any { it in FORGET_LABELS }
        val isDetailsActionButton = isForgetButtonResourceId(sourceId) &&
            (hasForgetLabel || normalizedLabels.isEmpty())

        if (!hasForgetLabel && !isDetailsActionButton) return
        if (!isNavigationRequested(this)) return

        val preferences = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        preferences.edit()
            .putBoolean(FORGET_CLICKED, true)
            .putLong(FORGET_CLICKED_AT, SystemClock.elapsedRealtime())
            .putInt(MISSING_SCANS, 0)
            .apply()

        Log.i(TAG, "Detected explicit Forget click for shizuku (id=$sourceId)")

        handler.removeCallbacks(scan)
        handler.postDelayed(scan, FORGET_SETTLE_DELAY_MS)
    }

    private fun inspectSettingsRootForUnpair(root: AccessibilityNodeInfo) {
        val preferences = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        if (containsResourceId(root, PAIRING_CODE_VIEW_ID)) {
            return
        }

        if (isShizukuDeviceDetailsScreen(root)) {
            markDetailsOpened(this)
            resetBackReturnedAt(preferences)
            resetMissingScans(preferences)
            return
        }

        val forgetWasClicked = preferences.getBoolean(FORGET_CLICKED, false)
        val detailsWereOpened = preferences.getBoolean(DETAILS_OPENED, false)
        val deviceIsPresent = containsPairedDeviceTitle(root)

        if (forgetWasClicked) {
            if (!hasSettingsList(root) || containsForgetButton(root)) {
                resetMissingScans(preferences)
                return
            }

            val forgetClickedAt = preferences.getLong(FORGET_CLICKED_AT, 0L)
            val elapsedSinceForget = SystemClock.elapsedRealtime() - forgetClickedAt
            if (forgetClickedAt <= 0L || elapsedSinceForget < FORGET_SETTLE_DELAY_MS) {
                resetMissingScans(preferences)
                return
            }

            if (deviceIsPresent) {
                resetMissingScans(preferences)
                return
            }

            val missingScans = incrementMissingScans(preferences)
            if (missingScans >= REQUIRED_EMPTY_SCANS_AFTER_FORGET) {
                AdbPairingState.setPaired(false)
                cancelNavigation(this)
                Log.i(TAG, "Confirmed shizuku absent from Android Paired devices after Forget; pairing state cleared")
            }
            return
        }

        if (detailsWereOpened) {
            if (!hasSettingsList(root) || containsForgetButton(root)) return

            val now = SystemClock.elapsedRealtime()
            val backReturnedAt = preferences.getLong(BACK_RETURNED_AT, 0L)
            if (backReturnedAt == 0L) {
                preferences.edit().putLong(BACK_RETURNED_AT, now).apply()
                return
            }

            if (now - backReturnedAt >= BACK_NAVIGATION_GRACE_MS) {
                cancelNavigation(this)
                Log.i(TAG, "Returned from Device details without Forget click; pairing state unchanged")
            }
            return
        }

        if (!isWirelessDebuggingScreen(root, preferences)) {
            return
        }
        markWirelessScreenSeen(preferences)

        if (deviceIsPresent) {
            resetMissingScans(preferences)
            AdbPairingState.setPaired(true)

            if (shouldRetryTap(preferences)) {
                recordTapAttempt(preferences)
                if (tryTapPairedDeviceRow(root)) {
                    Log.i(TAG, "Opened native details for paired device shizuku")
                }
            }
            return
        }

        if (tryScrollDownForPairedDevices(root, preferences)) {
            resetMissingScans(preferences)
            return
        }

        // We are on the Wireless debugging screen, reached the end of the list,
        // and shizuku is not present in Android's Paired devices list.
        val missingScans = incrementMissingScans(preferences)
        if (missingScans >= REQUIRED_EMPTY_SCANS_ABSENT) {
            AdbPairingState.setPaired(false)
            cancelNavigation(this)
            Log.i(TAG, "Confirmed shizuku already absent from Wireless debugging; pairing state cleared")
        }
    }

    private fun isShizukuDeviceDetailsScreen(node: AccessibilityNodeInfo): Boolean {
        return containsForgetButton(node) && containsDeviceNameToken(node)
    }

    private fun containsDeviceNameToken(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false
        val text = normalizeLabel(node.text?.toString().orEmpty())
        val desc = normalizeLabel(node.contentDescription?.toString().orEmpty())
        if (DEVICE_NAME_TOKEN_REGEX.containsMatchIn(text) || DEVICE_NAME_TOKEN_REGEX.containsMatchIn(desc)) {
            return true
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                containsDeviceNameToken(child)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (found) return true
        }
        return false
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo, maxSteps: Int = 4): Boolean {
        var current = node.parent
        var step = 0
        while (current != null && step < maxSteps) {
            if (current.isClickable && current.isVisibleToUser) {
                @Suppress("DEPRECATION")
                current.recycle()
                return true
            }
            val next = current.parent
            @Suppress("DEPRECATION")
            current.recycle()
            current = next
            step++
        }
        if (current != null) {
            @Suppress("DEPRECATION")
            current.recycle()
        }
        return false
    }

    private fun hasSettingsList(node: AccessibilityNodeInfo): Boolean {
        return containsResourceId(node, SETTINGS_LIST_ID) ||
            containsResourceId(node, ANDROID_LIST_ID)
    }

    private fun isWirelessDebuggingScreen(
        node: AccessibilityNodeInfo,
        preferences: SharedPreferences
    ): Boolean {
        if (!hasSettingsList(node)) return false

        if (preferences.getBoolean(WIRELESS_SCREEN_SEEN, false)) {
            return true
        }

        return containsAnyExactText(node, WIRELESS_DEBUGGING_TITLES) ||
            containsPairedDeviceTitle(node) ||
            containsResourceId(node, PAIRED_DEVICE_GEAR_ID)
    }

    private fun isForgetButtonResourceId(id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        return id == DETAIL_FORGET_BUTTON_ID ||
            id == DETAIL_FORGET_ALT_BUTTON_ID ||
            id == "android:id/button1" ||
            id == "android:id/button2" ||
            id.endsWith(":id/button1") ||
            id.endsWith(":id/button2")
    }

    private fun containsForgetButton(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false

        val id = node.viewIdResourceName
        if (isForgetButtonResourceId(id)) {
            val labels = mutableListOf<String>()
            collectNodeLabels(node, labels, maxDepth = 2)
            val normalized = labels.map(::normalizeLabel)
            if (normalized.any { it in FORGET_LABELS } ||
                ((id == DETAIL_FORGET_BUTTON_ID || id == DETAIL_FORGET_ALT_BUTTON_ID) &&
                    normalized.none { it in CANCEL_LABELS })
            ) {
                return true
            }
        }

        val ownLabel = normalizeLabel(
            node.text?.toString().orEmpty().ifBlank { node.contentDescription?.toString().orEmpty() }
        )
        if (ownLabel in FORGET_LABELS && (node.isClickable || hasClickableAncestor(node))) {
            return true
        }

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                containsForgetButton(child)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (found) return true
        }
        return false
    }

    private fun collectNodeLabels(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        maxDepth: Int
    ) {
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)

        if (maxDepth <= 0) return

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            try {
                collectNodeLabels(child, out, maxDepth - 1)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    private fun containsResourceId(node: AccessibilityNodeInfo, resourceId: String): Boolean {
        if (!node.isVisibleToUser) return false
        if (node.viewIdResourceName == resourceId) return true

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                containsResourceId(child, resourceId)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (found) return true
        }
        return false
    }

    private fun containsExactText(node: AccessibilityNodeInfo, expected: String): Boolean {
        return containsAnyExactText(node, setOf(normalizeLabel(expected)))
    }

    private fun containsAnyExactText(node: AccessibilityNodeInfo, expected: Set<String>): Boolean {
        if (!node.isVisibleToUser) return false

        val text = normalizeLabel(node.text?.toString().orEmpty())
        val description = normalizeLabel(node.contentDescription?.toString().orEmpty())
        if (text in expected || description in expected) return true

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                containsAnyExactText(child, expected)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (found) return true
        }
        return false
    }

    private fun containsPairedDeviceTitle(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false
        if (isPairedDeviceTitle(node)) return true

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                containsPairedDeviceTitle(child)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (found) return true
        }
        return false
    }

    private fun isPairedDeviceTitle(node: AccessibilityNodeInfo): Boolean {
        val text = node.text?.toString()?.trim()
        val description = node.contentDescription?.toString()?.trim()
        val matchesName = text.equals(DEVICE_NAME, ignoreCase = true) ||
            description.equals(DEVICE_NAME, ignoreCase = true)
        if (!matchesName) return false

        if (node.viewIdResourceName == PREFERENCE_TITLE_ID) return true
        return hasClickableRowAncestor(node)
    }

    private fun hasClickableRowAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node.parent
        var steps = 0
        while (current != null && steps < 6) {
            if (current.isClickable && current.isVisibleToUser) {
                @Suppress("DEPRECATION")
                current.recycle()
                return true
            }
            val next = current.parent
            @Suppress("DEPRECATION")
            current.recycle()
            current = next
            steps++
        }
        if (current != null) {
            @Suppress("DEPRECATION")
            current.recycle()
        }
        return false
    }

    private fun tryTapPairedDeviceRow(node: AccessibilityNodeInfo): Boolean {
        return tryTapPairedDeviceRow(node, requireWidget = true) ||
            tryTapPairedDeviceRow(node, requireWidget = false)
    }

    private fun tryTapPairedDeviceRow(
        node: AccessibilityNodeInfo,
        requireWidget: Boolean
    ): Boolean {
        if (!node.isVisibleToUser) return false

        if (isPairedDeviceTitle(node)) {
            if (tapRowAncestor(node, requireWidget)) return true
        }

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val tapped = try {
                tryTapPairedDeviceRow(child, requireWidget)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (tapped) return true
        }
        return false
    }

    private fun tapRowAncestor(
        titleNode: AccessibilityNodeInfo,
        requireWidget: Boolean
    ): Boolean {
        var current: AccessibilityNodeInfo? = titleNode.parent
        while (current != null) {
            if (current.isClickable) {
                return try {
                    if (!current.isVisibleToUser) {
                        false
                    } else {
                        val hasSettingsWidget = !requireWidget ||
                            containsResourceId(current, PAIRED_DEVICE_GEAR_ID) ||
                            containsResourceId(current, WIDGET_FRAME_ID)
                        if (!hasSettingsWidget) {
                            false
                        } else if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            true
                        } else {
                            val bounds = Rect()
                            current.getBoundsInScreen(bounds)
                            !bounds.isEmpty && tapBounds(bounds)
                        }
                    }
                } finally {
                    @Suppress("DEPRECATION")
                    current.recycle()
                }
            }

            val next = current.parent
            @Suppress("DEPRECATION")
            current.recycle()
            current = next
        }
        return false
    }

    private fun tryScrollDownForPairedDevices(
        root: AccessibilityNodeInfo,
        preferences: SharedPreferences
    ): Boolean {
        val attempts = preferences.getInt(SCROLL_ATTEMPTS, 0)
        if (attempts >= MAX_SCROLL_ATTEMPTS) {
            return false
        }

        val scrolled =
            scrollForwardById(root, SETTINGS_LIST_ID) ||
                scrollForwardById(root, ANDROID_LIST_ID)

        if (scrolled) {
            preferences.edit()
                .putInt(SCROLL_ATTEMPTS, attempts + 1)
                .apply()
            Log.d(TAG, "Scrolled Wireless debugging list, attempt ${attempts + 1}")
        }
        return scrolled
    }

    private fun scrollForwardById(node: AccessibilityNodeInfo, resourceId: String): Boolean {
        if (!node.isVisibleToUser) return false
        if (node.viewIdResourceName == resourceId && node.isScrollable) {
            val canScrollForward = node.actionList.any {
                it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            if (!canScrollForward) return false
            return node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        }

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val scrolled = try {
                scrollForwardById(child, resourceId)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (scrolled) return true
        }
        return false
    }

    private fun tapBounds(bounds: Rect): Boolean {
        if (bounds.isEmpty) return false

        val path = Path().apply {
            moveTo(bounds.exactCenterX(), bounds.exactCenterY())
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, TAP_DURATION_MS))
            .build()

        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun markDetailsOpened(context: Context) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (preferences.getBoolean(DETAILS_OPENED, false)) return

        preferences.edit()
            .putBoolean(DETAILS_OPENED, true)
            .putLong(DETAILS_OPENED_AT, SystemClock.elapsedRealtime())
            .putLong(BACK_RETURNED_AT, 0L)
            .putInt(MISSING_SCANS, 0)
            .apply()

        Log.i(TAG, "Confirmed details screen for shizuku")
    }

    private fun wereDetailsOpened(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(DETAILS_OPENED, false)
    }

    private fun markWirelessScreenSeen(preferences: SharedPreferences) {
        if (!preferences.getBoolean(WIRELESS_SCREEN_SEEN, false)) {
            preferences.edit().putBoolean(WIRELESS_SCREEN_SEEN, true).apply()
        }
    }

    private fun resetLeftSettingsAt(preferences: SharedPreferences) {
        if (preferences.getLong(LEFT_SETTINGS_AT, 0L) != 0L) {
            preferences.edit().putLong(LEFT_SETTINGS_AT, 0L).apply()
        }
    }

    private fun resetLinkSyncLeftSettingsAt(preferences: SharedPreferences) {
        if (preferences.getLong(LINK_SYNC_LEFT_AT, 0L) != 0L) {
            preferences.edit().putLong(LINK_SYNC_LEFT_AT, 0L).apply()
        }
    }

    private fun resetBackReturnedAt(preferences: SharedPreferences) {
        if (preferences.getLong(BACK_RETURNED_AT, 0L) != 0L) {
            preferences.edit().putLong(BACK_RETURNED_AT, 0L).apply()
        }
    }

    private fun resetMissingScans(preferences: SharedPreferences) {
        if (preferences.getInt(MISSING_SCANS, 0) != 0) {
            preferences.edit().putInt(MISSING_SCANS, 0).apply()
        }
    }

    private fun incrementMissingScans(preferences: SharedPreferences): Int {
        val next = preferences.getInt(MISSING_SCANS, 0) + 1
        preferences.edit().putInt(MISSING_SCANS, next).apply()
        return next
    }

    private fun shouldRetryTap(preferences: SharedPreferences): Boolean {
        val lastAttempt = preferences.getLong(LAST_TAP_AT, 0L)
        val now = SystemClock.elapsedRealtime()
        return lastAttempt == 0L || now - lastAttempt >= TAP_RETRY_INTERVAL_MS
    }

    private fun recordTapAttempt(preferences: SharedPreferences) {
        preferences.edit().putLong(LAST_TAP_AT, SystemClock.elapsedRealtime()).apply()
    }

    companion object {
        private const val TAG = "ShizukuWirelessAdb"
        private const val SETTINGS_PACKAGE = "com.android.settings"

        private const val SETTINGS_LIST_ID = "com.android.settings:id/recycler_view"
        private const val ANDROID_LIST_ID = "android:id/list"
        private const val PREFERENCE_TITLE_ID = "android:id/title"
        private const val WIDGET_FRAME_ID = "android:id/widget_frame"
        private const val PAIRED_DEVICE_GEAR_ID = "com.android.settings:id/settings_button_no_background"
        private const val PAIRING_CODE_VIEW_ID = "com.android.settings:id/pairing_code"

        private const val DETAIL_FORGET_BUTTON_ID = "com.android.settings:id/button1"
        private const val DETAIL_FORGET_ALT_BUTTON_ID = "com.android.settings:id/button2"

        private const val DEVICE_NAME = "shizuku"

        private val WIRELESS_DEBUGGING_TITLES = setOf(
            "use wireless debugging",
            "pair device with pairing code",
            "paired devices",
            "ip address & port",
            "usar depuracion inalambrica",
            "usar depuracion por wifi",
            "usar la depuracion inalambrica",
            "usar la depuracion por wifi",
            "depuracion inalambrica",
            "vincular dispositivo con codigo de sincronizacion",
            "emparejar dispositivo con codigo de emparejamiento",
            "dispositivos emparejados",
            "dispositivos vinculados",
            "direccion ip y puerto",
            "usar depuracao sem fio",
            "usar a depuracao sem fio",
            "usar depuracao sem fios",
            "usar a depuracao sem fios",
            "usar depuracao por wi-fi",
            "usar a depuracao por wi-fi",
            "parear dispositivo com codigo de pareamento",
            "parear o dispositivo com codigo de pareamento",
            "dispositivos pareados",
            "endereco ip e porta"
        ).map(::normalizeLabel).toSet()

        private val FORGET_LABELS = setOf(
            "forget",
            "olvidar",
            "esquecer",
            "eliminar",
            "quitar",
            "remove"
        ).map(::normalizeLabel).toSet()

        private val CANCEL_LABELS = setOf(
            "cancel",
            "cancelar",
            "back",
            "atras",
            "voltar",
            "navigate up"
        ).map(::normalizeLabel).toSet()

        private const val PREFS = "wireless_adb_unpair_navigation"

        private const val REQUESTED = "requested"
        private const val REQUESTED_AT = "requested_at_elapsed"
        private const val WIRELESS_SCREEN_SEEN = "wireless_screen_seen"

        private const val DETAILS_OPENED = "details_opened"
        private const val DETAILS_OPENED_AT = "details_opened_at"
        private const val BACK_RETURNED_AT = "back_returned_at"

        private const val FORGET_CLICKED = "forget_clicked"
        private const val FORGET_CLICKED_AT = "forget_clicked_at"

        private const val LEFT_SETTINGS_AT = "left_settings_at"
        private const val MISSING_SCANS = "missing_scans"
        private const val SCROLL_ATTEMPTS = "scroll_attempts"
        private const val MAX_SCROLL_ATTEMPTS = 20
        private const val LAST_TAP_AT = "last_tap_at"

        private const val LINK_SYNC_REQUESTED = "link_sync_requested"
        private const val LINK_SYNC_AT = "link_sync_at"
        private const val LINK_SYNC_LEFT_AT = "link_sync_left_at"

        private const val REQUEST_TIMEOUT_MS = 5 * 60_000L
        private const val LINK_SYNC_TIMEOUT_MS = 2 * 60_000L
        private const val LINK_SYNC_NON_SETTINGS_TIMEOUT_MS = 2_000L
        private val DEVICE_NAME_TOKEN_REGEX = Regex("""\bshizuku\b""")

        private const val SCAN_INTERVAL_MS = 160L
        private const val EVENT_DEBOUNCE_MS = 40L
        private const val TAP_RETRY_INTERVAL_MS = 1_200L
        private const val TAP_DURATION_MS = 60L

        private const val LEFT_SETTINGS_CANCEL_MS = 800L
        private const val BACK_NAVIGATION_GRACE_MS = 800L
        private const val FORGET_SETTLE_DELAY_MS = 150L
        private const val FORGET_TRANSITION_TIMEOUT_MS = 5_000L
        private const val REQUIRED_EMPTY_SCANS_AFTER_FORGET = 1
        private const val REQUIRED_EMPTY_SCANS_ABSENT = 4

        private fun normalizeLabel(value: String): String {
            val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
            return decomposed
                .replace(Regex("\\p{M}+"), "")
                .lowercase(Locale.ROOT)
                .replace('\u00A0', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private val REQUEST_LOCK = Any()

        fun isEnabled(context: Context): Boolean {
            val raw = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val expected = ComponentName(context, WirelessAdbUnpairAccessibilityService::class.java).flattenToString()
            val shortExpected = ComponentName(context, WirelessAdbUnpairAccessibilityService::class.java).flattenToShortString()
            return raw.split(':').any {
                it.equals(expected, ignoreCase = true) || it.equals(shortExpected, ignoreCase = true)
            }
        }

        fun requestNavigation(context: Context) {
            synchronized(REQUEST_LOCK) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(REQUESTED, true)
                    .putLong(REQUESTED_AT, SystemClock.elapsedRealtime())
                    .putBoolean(WIRELESS_SCREEN_SEEN, false)
                    .putBoolean(DETAILS_OPENED, false)
                    .putLong(DETAILS_OPENED_AT, 0L)
                    .putLong(BACK_RETURNED_AT, 0L)
                    .putBoolean(FORGET_CLICKED, false)
                    .putLong(FORGET_CLICKED_AT, 0L)
                    .putLong(LEFT_SETTINGS_AT, 0L)
                    .putInt(MISSING_SCANS, 0)
                    .putInt(SCROLL_ATTEMPTS, 0)
                    .putLong(LAST_TAP_AT, 0L)
                    .remove(LINK_SYNC_REQUESTED)
                    .remove(LINK_SYNC_AT)
                    .remove(LINK_SYNC_LEFT_AT)
                    .apply()
            }
        }

        fun cancelNavigation(context: Context) {
            synchronized(REQUEST_LOCK) {
                clearRequest(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
            }
        }

        fun requestLinkSync(context: Context) {
            synchronized(REQUEST_LOCK) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(LINK_SYNC_REQUESTED, true)
                    .putLong(LINK_SYNC_AT, SystemClock.elapsedRealtime())
                    .putLong(LINK_SYNC_LEFT_AT, 0L)
                    .apply()
            }
        }

        fun cancelLinkSync(context: Context) {
            synchronized(REQUEST_LOCK) {
                clearLinkSync(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
            }
        }

        fun onHostResumed(context: Context) {
            synchronized(REQUEST_LOCK) {
                val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (preferences.getBoolean(REQUESTED, false)) {
                    if (preferences.getBoolean(FORGET_CLICKED, false)) {
                        AdbPairingState.setPaired(false)
                    }
                    clearRequest(preferences)
                }
                clearLinkSync(preferences)
            }
        }

        private fun isNavigationRequested(context: Context): Boolean {
            return synchronized(REQUEST_LOCK) {
                val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (!preferences.getBoolean(REQUESTED, false)) {
                    return@synchronized false
                }

                val requestedAt = preferences.getLong(REQUESTED_AT, 0L)
                val now = SystemClock.elapsedRealtime()
                val active = requestedAt > 0L &&
                    now >= requestedAt &&
                    now - requestedAt <= REQUEST_TIMEOUT_MS

                if (!active) {
                    clearRequest(preferences)
                }
                active
            }
        }

        private fun isLinkSyncRequested(context: Context): Boolean {
            return synchronized(REQUEST_LOCK) {
                val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (!preferences.getBoolean(LINK_SYNC_REQUESTED, false)) {
                    return@synchronized false
                }

                val syncAt = preferences.getLong(LINK_SYNC_AT, 0L)
                val now = SystemClock.elapsedRealtime()
                val active = syncAt > 0L &&
                    now >= syncAt &&
                    now - syncAt <= LINK_SYNC_TIMEOUT_MS

                if (!active) {
                    clearLinkSync(preferences)
                }
                active
            }
        }

        private fun clearRequest(preferences: SharedPreferences) {
            preferences.edit()
                .remove(REQUESTED)
                .remove(REQUESTED_AT)
                .remove(WIRELESS_SCREEN_SEEN)
                .remove(DETAILS_OPENED)
                .remove(DETAILS_OPENED_AT)
                .remove(BACK_RETURNED_AT)
                .remove(FORGET_CLICKED)
                .remove(FORGET_CLICKED_AT)
                .remove(LEFT_SETTINGS_AT)
                .remove(MISSING_SCANS)
                .remove(SCROLL_ATTEMPTS)
                .remove(LAST_TAP_AT)
                .apply()
        }

        private fun clearLinkSync(preferences: SharedPreferences) {
            preferences.edit()
                .remove(LINK_SYNC_REQUESTED)
                .remove(LINK_SYNC_AT)
                .remove(LINK_SYNC_LEFT_AT)
                .apply()
        }
    }
}
