package moe.shizuku.manager.adb

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import moe.shizuku.manager.MainActivity
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AutomaticPairingCode private constructor() {

    fun interface Listener {
        fun onCodeCaptured(code: String, port: Int?)
    }

    private val lock = Any()
    private val latch = CountDownLatch(1)

    private var code: String? = null
    private var finished = false

    fun await(timeout: Long, unit: TimeUnit): String? {
        if (!latch.await(timeout, unit)) return null

        return synchronized(lock) {
            if (finished) null else code
        }
    }

    fun cancel() {
        synchronized(lock) {
            if (finished) return

            finished = true
            code = null
            latch.countDown()
        }
    }

    internal fun publish(value: String) {
        if (!CODE_PATTERN.matches(value)) return

        synchronized(lock) {
            if (finished || code != null) return

            code = value
            latch.countDown()
        }
    }

    private fun isAwaitingCode(): Boolean = synchronized(lock) {
        !finished && code == null
    }

    companion object {
        private val activeLock = Any()
        private val CODE_PATTERN = Regex("[0-9]{6}")
        private val listeners = CopyOnWriteArraySet<Listener>()

        @Volatile
        private var active: AutomaticPairingCode? = null

        fun begin(): AutomaticPairingCode = synchronized(activeLock) {
            active?.cancel()

            AutomaticPairingCode().also {
                active = it
            }
        }

        fun registerListener(listener: Listener) {
            listeners.add(listener)
        }

        fun unregisterListener(listener: Listener) {
            listeners.remove(listener)
        }

        internal fun isAwaitingCode(): Boolean {
            if (listeners.isNotEmpty()) return true
            val session = synchronized(activeLock) { active }
                ?: return false
            return session.isAwaitingCode()
        }

        internal fun capture(value: String, port: Int? = null) {
            if (!CODE_PATTERN.matches(value)) return

            val session = synchronized(activeLock) { active }
            session?.publish(value)

            for (listener in listeners) {
                listener.onCodeCaptured(value, port)
            }
        }

        fun finish(session: AutomaticPairingCode) {
            session.cancel()

            synchronized(activeLock) {
                if (active === session) {
                    active = null
                }
            }
        }
    }
}

class AdbPairingAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!AutomaticPairingCode.isAwaitingCode()) return
        if (event?.packageName?.toString() != SETTINGS_PACKAGE) return

        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return

        try {
            if (!AutomaticPairingCode.isAwaitingCode()) return
            if (root.packageName?.toString() != SETTINGS_PACKAGE) return

            val code = findPairingCode(root) ?: return
            val port = findPairingPort(root)
            Log.i(TAG, "Captured 6-digit pairing code automatically (port=${port ?: "mDNS"})")
            AutomaticPairingCode.capture(code, port)
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun navigateBackToShizuku() {
        mainHandler.post {
            val launched = runCatching {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
                startActivity(intent)
                true
            }.onFailure { error ->
                Log.w(TAG, "Unable to return directly to MainActivity", error)
            }.getOrDefault(false)

            if (!launched) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    private fun findPairingCode(root: AccessibilityNodeInfo): String? {
        val canonical = findPairingCodeByViewId(root)
        if (canonical.first) return canonical.second

        if (!hasPairingDialogContext(root)) return null

        return findSixDigitCode(root)
    }

    private fun findPairingPort(root: AccessibilityNodeInfo): Int? {
        val canonicalPort = findPortByViewId(root, PAIRING_IP_PORT_VIEW_ID)
        if (canonicalPort != null) return canonicalPort

        if (hasPairingDialogContext(root)) {
            return findPortInText(root)
        }
        return null
    }

    private fun findPortByViewId(
        node: AccessibilityNodeInfo,
        resourceId: String
    ): Int? {
        if (node.viewIdResourceName == resourceId) {
            return findPortInText(node)
        }

        for (index in 0 until node.childCount) {
            if (!AutomaticPairingCode.isAwaitingCode()) return null
            val child = node.getChild(index) ?: continue
            try {
                val port = findPortByViewId(child, resourceId)
                if (port != null) return port
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
        return null
    }

    private fun findPortInText(node: AccessibilityNodeInfo): Int? {
        extractPort(node.text?.toString().orEmpty())?.let { return it }
        extractPort(node.contentDescription?.toString().orEmpty())?.let { return it }

        for (index in 0 until node.childCount) {
            if (!AutomaticPairingCode.isAwaitingCode()) return null
            val child = node.getChild(index) ?: continue
            try {
                val port = findPortInText(child)
                if (port != null) return port
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
        return null
    }

    private fun extractPort(value: String): Int? {
        val match = Regex("""(?:\d{1,3}\.){3}\d{1,3}:([0-9]{1,5})""").find(value)
            ?: Regex(""":([0-9]{4,5})(?![0-9])""").find(value)
            ?: return null
        val port = match.groupValues[1].toIntOrNull() ?: return null
        return port.takeIf { it in 1..65535 }
    }

    private fun findPairingCodeByViewId(
        node: AccessibilityNodeInfo
    ): Pair<Boolean, String?> {
        if (node.viewIdResourceName == PAIRING_CODE_VIEW_ID) {
            return Pair(true, findSixDigitCode(node))
        }

        for (index in 0 until node.childCount) {
            if (!AutomaticPairingCode.isAwaitingCode()) {
                return Pair(false, null)
            }

            val child = node.getChild(index) ?: continue

            try {
                val result = findPairingCodeByViewId(child)
                if (result.first) return result
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }

        return Pair(false, null)
    }

    private fun hasPairingDialogContext(root: AccessibilityNodeInfo): Boolean {
        val text = StringBuilder()
        collectText(root, text)

        val context = text.toString().lowercase()

        val pairingTerms = listOf(
            "pair",
            "pairing",
            "emparej",
            "emparelh",
            "parear",
            "pareamento",
            "vincul",
            "wireless debugging",
            "depuración inalámbrica",
            "depuracao sem fio",
            "depuração sem fio"
        )

        val codeTerms = listOf(
            "code",
            "código",
            "codigo",
            "passcode",
            "pin de pareamento",
            "pin de emparejamiento"
        )

        val hasPairingTerm = pairingTerms.any { context.contains(it) }
        val hasCodeTerm = codeTerms.any { context.contains(it) }

        return hasPairingTerm &&
            hasCodeTerm &&
            hasClickableDialogAction(root)
    }

    private fun collectText(
        node: AccessibilityNodeInfo,
        output: StringBuilder
    ) {
        if (!AutomaticPairingCode.isAwaitingCode()) return

        node.text?.toString()?.let {
            output.append(' ').append(it)
        }

        node.contentDescription?.toString()?.let {
            output.append(' ').append(it)
        }

        for (index in 0 until node.childCount) {
            if (!AutomaticPairingCode.isAwaitingCode()) return

            val child = node.getChild(index) ?: continue

            try {
                collectText(child, output)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    private fun hasClickableDialogAction(node: AccessibilityNodeInfo): Boolean {
        val label = "${node.text ?: ""} ${node.contentDescription ?: ""}"
            .trim()
            .lowercase()

        if (node.isClickable &&
            DIALOG_ACTION_LABELS.any { action ->
                label == action || label == "$action button"
            }
        ) {
            return true
        }

        for (index in 0 until node.childCount) {
            if (!AutomaticPairingCode.isAwaitingCode()) return false

            val child = node.getChild(index) ?: continue

            try {
                if (hasClickableDialogAction(child)) return true
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }

        return false
    }

    private fun findSixDigitCode(node: AccessibilityNodeInfo): String? {
        if (!AutomaticPairingCode.isAwaitingCode()) return null

        extract(node.text?.toString().orEmpty())?.let {
            return it
        }

        extract(node.contentDescription?.toString().orEmpty())?.let {
            return it
        }

        for (index in 0 until node.childCount) {
            if (!AutomaticPairingCode.isAwaitingCode()) return null

            val child = node.getChild(index) ?: continue

            try {
                val code = findSixDigitCode(child)
                if (code != null) return code
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }

        return null
    }

    private fun extract(value: String): String? =
        Regex("""(?<![0-9])[0-9]{6}(?![0-9])""").find(value)?.value

    override fun onInterrupt() = Unit

    companion object {
        private const val TAG = "AdbPairingAccessibility"
        private const val SETTINGS_PACKAGE = "com.android.settings"

        private const val PAIRING_CODE_VIEW_ID =
            "com.android.settings:id/pairing_code"
        private const val PAIRING_IP_PORT_VIEW_ID =
            "com.android.settings:id/ip_address"

        @Volatile
        private var instanceRef: WeakReference<AdbPairingAccessibilityService>? = null

        fun requestReturnToApp() {
            instanceRef?.get()?.navigateBackToShizuku()
        }

        private val DIALOG_ACTION_LABELS = listOf(
            "cancel",
            "cancelar",
            "fechar",
            "cerrar",
            "close",
            "annuler",
            "abbrechen",
            "dismiss",
            "ok",
            "done",
            "pair",
            "emparejar",
            "emparelhar",
            "parear",
            "vincular",
            "aceptar",
            "aceitar",
            "concluir",
            "concluído",
            "feito",
            "finalizar"
        )
    }
}
