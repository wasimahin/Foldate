// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.power

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.ResultReceiver
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * What the `cmd` tool does, without starting a process: the shell-command transaction straight to a system
 * service's binder, with a pipe for the output and a receiver for the exit code. A few milliseconds instead of tens.
 * Each service checks the caller itself, so most commands only work from the Shizuku helper (shell).
 */
object ShellTransaction {
    /** The result when the command ran but its exit code never arrived: it may well have worked. */
    const val UNKNOWN = -1

    /** IBinder.SHELL_COMMAND_TRANSACTION: '_CMD'. */
    private const val SHELL_COMMAND_TRANSACTION =
        ('_'.code shl 24) or ('C'.code shl 16) or ('M'.code shl 8) or 'D'.code

    private val binders = HashMap<String, IBinder?>()

    /** A system service's binder, or null. ServiceManager is hidden; HiddenApiBypass opens it. */
    @SuppressLint("PrivateApi")
    @Synchronized
    fun service(name: String): IBinder? = binders.getOrPut(name) {
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/os/ServiceManager;")
            val sm = Class.forName("android.os.ServiceManager")
            sm.getMethod("getService", String::class.java).invoke(null, name) as IBinder?
        }.getOrNull()
    }

    /**
     * Runs one command on [binder]. Returns the exit code ([UNKNOWN] if it never came back) and the output. The output
     * is read while the command runs, so a long one (a task list) can't fill the pipe and stall the service.
     */
    fun run(binder: IBinder, args: Array<String>, timeoutMs: Long = 1_500): Pair<Int, String> {
        val pipe = ParcelFileDescriptor.createPipe()
        val input = ParcelFileDescriptor.open(File("/dev/null"), ParcelFileDescriptor.MODE_READ_ONLY)
        val done = CountDownLatch(1)
        var code = UNKNOWN
        val receiver = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                code = resultCode
                done.countDown()
            }
        }
        val output = StringBuilder()
        val reader = thread(name = "foldate-shell-out", isDaemon = true) {
            runCatching {
                val text = ParcelFileDescriptor.AutoCloseInputStream(pipe[0]).bufferedReader().use { it.readText() }
                synchronized(output) { output.append(text) }
            }
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeFileDescriptor(input.fileDescriptor)
            data.writeFileDescriptor(pipe[1].fileDescriptor)
            data.writeFileDescriptor(pipe[1].fileDescriptor)
            data.writeStringArray(args)
            data.writeStrongBinder(null) // no ShellCallback
            receiver.writeToParcel(data, 0)
            binder.transact(SHELL_COMMAND_TRANSACTION, data, reply, 0)
            reply.readException()
        } finally {
            data.recycle()
            reply.recycle()
            input.close()
            pipe[1].close()
        }
        // The command has run by the time transact returns; the rest of the output and the exit code follow.
        reader.join(timeoutMs)
        done.await(timeoutMs, TimeUnit.MILLISECONDS)
        return code to synchronized(output) { output.toString() }.trim()
    }
}
