package moe.shizuku.manager.adb

import android.os.CancellationSignal
import android.util.Log
import dev.dspaula.ext.runtime.start.adb.PairingCodeProvider
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AndroidPairingCodeProvider(
    private val key: AdbKey
) : PairingCodeProvider {

    override fun pair(
        host: String,
        port: Int,
        cancellationSignal: CancellationSignal
    ): Boolean {
        if (cancellationSignal.isCanceled) return false

        val session = AutomaticPairingCode.begin()
        val activeClient = AtomicReference<AdbPairingClient?>(null)

        cancellationSignal.setOnCancelListener {
            AutomaticPairingCode.finish(session)
            activeClient.getAndSet(null)?.close()
        }

        return try {
            val code = session.await(90, TimeUnit.SECONDS)
                ?: return false

            if (cancellationSignal.isCanceled) return false

            val client = AdbPairingClient(host, port, code, key)
            activeClient.set(client)

            if (cancellationSignal.isCanceled) {
                client.close()
                return false
            }

            client.start() && !cancellationSignal.isCanceled
        } catch (interrupted: InterruptedException) {
            try {
                cancellationSignal.cancel()
            } catch (cancelFailure: RuntimeException) {
                if (cancelFailure !== interrupted) {
                    interrupted.addSuppressed(cancelFailure)
                }
            }

            Thread.currentThread().interrupt()
            false
        } catch (_: AdbInvalidPairingCodeException) {
            if (!cancellationSignal.isCanceled) {
                Log.w(
                    "AndroidPairingCode",
                    "Wireless ADB pairing rejected: invalid pairing code"
                )
            }
            false
        } catch (failure: Exception) {
            if (!cancellationSignal.isCanceled) {
                Log.w(
                    "AndroidPairingCode",
                    "Wireless ADB pairing failed: ${failure.javaClass.simpleName}"
                )
            }
            false
        } finally {
            cancellationSignal.setOnCancelListener(null)
            AutomaticPairingCode.finish(session)
            activeClient.getAndSet(null)?.close()
        }
    }
}
