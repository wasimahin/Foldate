// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The only device-state commands Foldate ever sends (docs/PLAN.md section 7 allowlist). */
sealed class DeviceStateCommand(val args: String) {
    data object PrintStates : DeviceStateCommand("print-states")
    data object PrintState : DeviceStateCommand("print-state")
    data class Request(val id: Int) : DeviceStateCommand("state $id")
    data object Reset : DeviceStateCommand("state reset")
}

/**
 * Where live mode gets the hinge from: the filtered fold log in, device-state commands out.
 * [ShizukuLink] (the optional boost), [BridgeLink] (a Mac over USB, test builds only) or [StandardLink] (no setup).
 */
interface PowerLink {
    interface Listener {
        fun onConnected(info: String)
        fun onLine(line: String)
        fun onDisconnected(why: String)
    }

    val name: String

    /** Whether this link can switch screens (Early wake). The no-setup link can't. */
    val canSwitchScreens: Boolean get() = true

    /** Whether the angle lines are measured. The no-setup link estimates them between checkpoints. */
    val exactAngle: Boolean get() = true

    fun start(listener: Listener)
    fun run(command: DeviceStateCommand, onResult: ((rc: Int, output: String) -> Unit)? = null)
    fun note(text: String) = Unit

    /** Nothing is moving and a request stays in force for a long time (the always-on cover screen): save battery. */
    fun relax(on: Boolean) = Unit
    fun stop()
}

/**
 * Talks to tools/bridge/foldate_bridge.py over `adb reverse tcp:47474`. Line protocol:
 * bridge → app `HELLO info`, `LOG line`, `DONE id rc output`; app → bridge `RUN id args`, `NOTE text`, `PING`.
 * The bridge enforces the same allowlist and resets the device state if this app disconnects.
 */
class BridgeLink(private val port: Int = PORT) : PowerLink {
    override val name = "Mac bridge"

    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    @Volatile private var writer: OutputStreamWriter? = null
    private val ids = AtomicInteger()
    private val waiting = ConcurrentHashMap<Int, (Int, String) -> Unit>()

    override fun start(listener: PowerLink.Listener) {
        if (running) return
        running = true
        thread(name = "foldate-bridge", isDaemon = true) {
            while (running) {
                try {
                    Socket().use { s ->
                        s.tcpNoDelay = true
                        s.connect(InetSocketAddress("127.0.0.1", port), 1_000)
                        socket = s
                        writer = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
                        val pinger = thread(name = "foldate-bridge-ping", isDaemon = true) {
                            try {
                                while (running && !s.isClosed) {
                                    send("PING")
                                    Thread.sleep(1_000)
                                }
                            } catch (_: InterruptedException) {
                            }
                        }
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                        while (running) {
                            val line = reader.readLine() ?: break
                            when {
                                line.startsWith("LOG ") -> listener.onLine(line.substring(4))
                                line.startsWith("DONE ") -> done(line)
                                line.startsWith("HELLO ") -> listener.onConnected(line.substring(6))
                            }
                        }
                        pinger.interrupt()
                    }
                    if (running) listener.onDisconnected("The bridge closed the connection")
                } catch (e: Exception) {
                    if (running) listener.onDisconnected(e.message ?: e.javaClass.simpleName)
                } finally {
                    writer = null
                    socket = null
                    waiting.clear()
                }
                if (running) Thread.sleep(1_000)
            }
        }
    }

    override fun run(command: DeviceStateCommand, onResult: ((Int, String) -> Unit)?) {
        val id = ids.incrementAndGet()
        if (onResult != null) waiting[id] = onResult
        send("RUN $id ${command.args}")
    }

    override fun note(text: String) = send("NOTE ${text.replace('\n', ' ')}")

    override fun stop() {
        running = false
        runCatching { socket?.close() }
    }

    private fun done(line: String) {
        val parts = line.split(" ", limit = 4)
        val id = parts.getOrNull(1)?.toIntOrNull() ?: return
        val rc = parts.getOrNull(2)?.toIntOrNull() ?: -1
        val out = parts.getOrNull(3).orEmpty().replace("\\n", "\n").replace("\\\\", "\\")
        waiting.remove(id)?.invoke(rc, out)
    }

    private fun send(text: String) {
        val w = writer ?: return
        try {
            synchronized(this) {
                w.write(text)
                w.write("\n")
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "send failed: ${e.message}")
            runCatching { socket?.close() }
        }
    }

    companion object {
        const val PORT = 47474
        private const val TAG = "FoldateBridge"
    }
}
