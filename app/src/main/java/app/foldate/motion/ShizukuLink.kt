// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import app.foldate.BuildConfig
import app.foldate.power.ILineSink
import app.foldate.power.IShell
import app.foldate.power.ShellService
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Power mode on the phone itself: Foldate's [ShellService] runs under Shizuku with shell access, streams the fold
 * log and runs the device-state allowlist. Same contract as [BridgeLink], no computer needed.
 */
class ShizukuLink(private val packageName: String) : PowerLink {
    override val name = "Shizuku"

    @Volatile private var running = false
    @Volatile private var shell: IShell? = null
    private var listener: PowerLink.Listener? = null
    private val commands = Executors.newSingleThreadExecutor { r -> Thread(r, "foldate-shizuku-cmd") }
    private var pinger: Thread? = null

    private val args = Shizuku.UserServiceArgs(ComponentName(packageName, ShellService::class.java.name))
        .daemon(true)
        .processNameSuffix("shell")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val sink = object : ILineSink.Stub() {
        override fun onLine(line: String) {
            listener?.onLine(line)
        }

        override fun onEnd(why: String) {
            if (running) listener?.onDisconnected("The fold log stopped: $why")
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            val s = binder?.takeIf { it.pingBinder() }?.let { IShell.Stub.asInterface(it) } ?: return
            shell = s
            try {
                s.startLog(sink, HingeLog.LOGCAT_REGEX, HingeLog.LOGCAT_TAGS.toTypedArray())
                listener?.onConnected("Shizuku ${runCatching { Shizuku.getVersion() }.getOrDefault(0)}")
            } catch (e: Exception) {
                listener?.onDisconnected("Shizuku helper failed: ${e.message}")
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            shell = null
            if (running) listener?.onDisconnected("Shizuku stopped")
        }
    }

    private val binderReceived = Shizuku.OnBinderReceivedListener { if (running) bind() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        shell = null
        if (running) listener?.onDisconnected("Shizuku stopped. Open Shizuku and tap Start.")
    }

    override fun start(listener: PowerLink.Listener) {
        if (running) return
        running = true
        this.listener = listener
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        pinger = thread(name = "foldate-shizuku-ping", isDaemon = true) {
            try {
                while (running) {
                    runCatching { shell?.ping() }
                    Thread.sleep(1_000)
                }
            } catch (_: InterruptedException) {
            }
        }
    }

    private fun bind() {
        try {
            Shizuku.bindUserService(args, connection)
        } catch (e: Exception) {
            listener?.onDisconnected("Couldn't start the Shizuku helper: ${e.message}")
        }
    }

    override fun run(command: DeviceStateCommand, onResult: ((Int, String) -> Unit)?) {
        commands.execute {
            val s = shell
            val (rc, out) = if (s == null) {
                -1 to "Shizuku isn't connected"
            } else {
                try {
                    val text = s.deviceState(command.args)
                    val nl = text.indexOf('\n')
                    (text.substring(0, nl.coerceAtLeast(0)).toIntOrNull() ?: -1) to text.substring(nl + 1)
                } catch (e: Exception) {
                    -1 to (e.message ?: "failed")
                }
            }
            onResult?.invoke(rc, out)
        }
    }

    override fun stop() {
        running = false
        pinger?.interrupt()
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        // After any command already queued (the service sends "state reset" while shutting down).
        commands.execute {
            runCatching { shell?.stopLog() }
            runCatching { Shizuku.unbindUserService(args, connection, false) }
            shell = null
        }
        commands.shutdown()
    }
}
