// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

/**
 * Android's screen-state service (`DeviceStateManager`) is not in the public SDK, so a plain app reaches it by
 * reflection. Listening to committed states needs no permission. Asking for a state is allowed only for states the
 * phone opens to apps, and only while the app is on top; anything else is refused with a SecurityException.
 */
class DeviceStates(context: Context) {
    data class Event(val method: String, val id: Int?, val name: String?, val text: String)

    private val app = context.applicationContext
    private var manager: Any? = null
    private var callback: Any? = null
    private var bypassed = false

    /** How reflection got in: "plain reflection", "hidden-API bypass", or why it failed. */
    @Volatile var access: String = "not tried"
        private set

    /** Name to id, from the phone's own list (filled by the first callback). */
    @Volatile var supported: Map<String, Int> = emptyMap()
        private set

    fun listen(executor: Executor, onEvent: (Event) -> Unit): String {
        if (callback != null) return access
        try {
            val m = app.getSystemService(SERVICE) ?: throw IllegalStateException("no $SERVICE service")
            val cbClass = Class.forName("$PKG.DeviceStateManager\$DeviceStateCallback")
            val register = lookup(m.javaClass, "registerCallback", Executor::class.java, cbClass)
            val cb = proxy(cbClass) { name, args -> onEvent(event(name, args)) }
            register.invoke(m, executor, cb)
            manager = m
            callback = cb
            access = if (bypassed) "hidden-API bypass" else "plain reflection"
        } catch (e: Throwable) {
            access = "blocked: ${describe(e)}"
        }
        return access
    }

    fun stop() {
        val m = manager ?: return
        val cb = callback ?: return
        runCatching {
            val cbClass = Class.forName("$PKG.DeviceStateManager\$DeviceStateCallback")
            lookup(m.javaClass, "unregisterCallback", cbClass).invoke(m, cb)
        }
        callback = null
    }

    /** Asks for state [id] with [flags]. The result arrives as text: thrown errors, or the request's callbacks. */
    fun request(id: Int, flags: Int, executor: Executor, onResult: (String) -> Unit) {
        val m = manager ?: app.getSystemService(SERVICE)
        if (m == null) {
            onResult("no $SERVICE service")
            return
        }
        try {
            val reqClass = Class.forName("$PKG.DeviceStateRequest")
            val builder = lookup(reqClass, "newBuilder", Int::class.javaPrimitiveType!!).invoke(null, id)!!
            lookup(builder.javaClass, "setFlags", Int::class.javaPrimitiveType!!).invoke(builder, flags)
            val request = lookup(builder.javaClass, "build").invoke(builder)
            val cbClass = Class.forName("$PKG.DeviceStateRequest\$Callback")
            val cb = proxy(cbClass) { name, _ -> onResult("callback: $name") }
            lookup(m.javaClass, "requestState", reqClass, Executor::class.java, cbClass).invoke(m, request, executor, cb)
            onResult("accepted (no error)")
        } catch (e: Throwable) {
            onResult("refused: ${describe(e)}")
        }
    }

    /**
     * The phone's physical state (the "base" state), which differs from the committed state while a request is in
     * force: during Early wake the committed state is OPENED while the hinge is still at TENT. Android keeps the
     * last state info it sent this app in DeviceStateManagerGlobal; null if that can't be read.
     */
    fun baseState(): Pair<Int, String>? = try {
        val reader = baseReader ?: makeBaseReader().also { baseReader = it }
        when (val base = reader()) {
            is Int -> supported.entries.firstOrNull { it.value == base }?.let { base to it.key }
            null -> null
            else -> idOf(base)
        }
    } catch (_: Throwable) {
        null
    }

    private var baseReader: (() -> Any?)? = null

    // Exempted from Android's hidden-API checks just below, before any lookup (as listen() does when it needs to).
    @SuppressLint("BlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi")
    private fun makeBaseReader(): () -> Any? {
        if (!bypassed) {
            bypassed = true
            HiddenApiBypass.addHiddenApiExemptions("Landroid/hardware/devicestate/")
        }
        val global = Class.forName("$PKG.DeviceStateManagerGlobal")
        val instance = global.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
        val infoField = global.getDeclaredField("mLastReceivedInfo").apply { isAccessible = true }
        val infoClass = Class.forName("$PKG.DeviceStateInfo")
        val baseField = infoClass.getDeclaredField("baseState").apply { isAccessible = true }
        return { infoField.get(instance)?.let { baseField.get(it) } }
    }

    /** A DeviceState object (Android 15 and later): its identifier and name. */
    private fun idOf(state: Any): Pair<Int, String>? {
        val cls = state.javaClass
        val id = runCatching { cls.getMethod("getIdentifier").invoke(state) as Int }.getOrNull()
        val name = runCatching { cls.getMethod("getName").invoke(state) as String }.getOrNull()
        if (id != null && name != null) return id to name
        if (id != null) return supported.entries.firstOrNull { it.value == id }?.let { id to it.key }
        return parse(state.toString())
    }

    fun cancel(): String {
        val m = manager ?: return "nothing to cancel"
        return try {
            lookup(m.javaClass, "cancelStateRequest").invoke(m)
            "cancelled"
        } catch (e: Throwable) {
            "cancel failed: ${describe(e)}"
        }
    }

    private fun lookup(cls: Class<*>, name: String, vararg types: Class<*>): Method = try {
        cls.getMethod(name, *types)
    } catch (e: NoSuchMethodException) {
        if (bypassed || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) throw e
        bypassed = true
        HiddenApiBypass.addHiddenApiExemptions("Landroid/hardware/devicestate/")
        cls.getMethod(name, *types)
    }

    private fun proxy(iface: Class<*>, onCall: (String, Array<out Any?>?) -> Unit): Any =
        Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { self, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args?.getOrNull(0)
                "toString" -> "Foldate${iface.simpleName}"
                else -> {
                    onCall(method.name, args)
                    null
                }
            }
        }

    private fun event(method: String, args: Array<out Any?>?): Event {
        val arg = args?.getOrNull(0)
        if (arg is List<*>) {
            val states = arg.mapNotNull { parse(it.toString()) }
            if (states.isNotEmpty()) supported = states.associate { it.second to it.first }
            return Event(method, null, null, states.joinToString(" ") { "${it.second}=${it.first}" })
        }
        if (arg is Int) {
            val name = supported.entries.firstOrNull { it.value == arg }?.key
            return Event(method, arg, name, arg.toString())
        }
        val parsed = arg?.let { parse(it.toString()) }
        return Event(method, parsed?.first, parsed?.second, arg?.toString().orEmpty())
    }

    private fun parse(text: String): Pair<Int, String>? =
        STATE.find(text)?.let { it.groupValues[1].toInt() to it.groupValues[2] }

    private fun describe(e: Throwable): String {
        val cause = if (e is InvocationTargetException) e.targetException ?: e else e
        return "${cause.javaClass.simpleName}: ${cause.message ?: ""}".take(300)
    }

    companion object {
        private const val SERVICE = "device_state"
        private const val PKG = "android.hardware.devicestate"
        private val STATE = Regex("""identifier=(\d+), name='([A-Z_]+)'""")
    }
}
