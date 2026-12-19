// Copyright (c) Microsoft. All rights reserved.
// Licensed under the MIT license. See LICENSE file in the project root for full license information.

package com.microsoft.hobl.agent

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import java.io.File
import java.lang.reflect.Method
import kotlin.system.exitProcess

// Wakes the DUT after standby, for al_standby and al_abl_standby.  Googlebooks disconnect Wi-Fi about 10 minutes
// after the screen turns off, so the HOBL host can't reach the DUT to wake it after a long standby.  This sets a
// wakeup alarm with Android's alarm service, the same kind of alarm an alarm-clock app sets, and presses the wake key
// when it fires; Wi-Fi then reconnects.  It is run as a separate program from the agent JAR, as the shell user, and
// exits after the alarm (or after <seconds> plus 10 minutes if the alarm never fires):
//
//   CLASSPATH=<path>/AluminiumAgent.jar setsid app_process / com.microsoft.hobl.agent.WakeTool <seconds> [log file]
object WakeTool {
    // AlarmManager.ELAPSED_REALTIME_WAKEUP, and FLAG_STANDALONE | FLAG_ALLOW_WHILE_IDLE so the alarm isn't batched with
    // others or deferred by Doze.
    private const val ELAPSED_REALTIME_WAKEUP = 2
    private const val FLAGS = 1 or 4
    private const val CALLING_PACKAGE = "com.android.shell"
    private const val TAG = "hobl_standby_wake"
    private const val LISTENER = "android.app.IAlarmListener"
    private const val COMPLETE_LISTENER = "android.app.IAlarmCompleteListener"

    private var log: File? = null
    private val done = Object()

    @JvmStatic
    fun main(args: Array<String>) {
        val seconds = args.getOrNull(0)?.toLongOrNull()?.takeIf { it > 0 } ?: usage()
        log = args.getOrNull(1)?.let { File(it) }
        try {
            setAlarm(seconds)
            say("Wake alarm set for $seconds seconds from now.")
            synchronized(done) { done.wait(seconds * 1000 + 600_000) }
            exitProcess(0)
        } catch (e: Throwable) {
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
            say(" ERROR - ${cause.javaClass.simpleName}: ${cause.message}")
            exitProcess(1)
        }
    }

    private fun usage(): Nothing {
        System.err.println("Usage: WakeTool <seconds> [log file]")
        exitProcess(2)
    }

    private fun say(message: String) {
        println(message)
        log?.appendText("${System.currentTimeMillis() / 1000} $message\n")
    }

    // Receives IAlarmListener.doAlarm(IAlarmCompleteListener) from the alarm service.
    internal class Listener(private val onAlarm: () -> Unit) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(LISTENER)
            val completion = data.readStrongBinder()
            onAlarm()
            completion?.let {
                val parcel = Parcel.obtain()
                try {
                    parcel.writeInterfaceToken(COMPLETE_LISTENER)
                    parcel.writeStrongBinder(this)
                    it.transact(IBinder.FIRST_CALL_TRANSACTION, parcel, null, IBinder.FLAG_ONEWAY)
                } finally {
                    parcel.recycle()
                }
            }
            return true
        }
    }

    private fun wake() {
        say("Wake alarm fired; waking the DUT.")
        try {
            Runtime.getRuntime().exec(arrayOf("input", "keyevent", "KEYCODE_WAKEUP")).waitFor()
        } catch (e: Exception) {
            say(" ERROR - The wake key couldn't be sent: ${e.message}")
        }
        synchronized(done) { done.notifyAll() }
    }

    // IAlarmManager.set's parameters, for the Android versions HOBL supports: (String callingPackage, int type,
    // long triggerAtTime, long windowLength, long interval, int flags, PendingIntent operation, IAlarmListener listener,
    // String listenerTag, WorkSource workSource, AlarmClockInfo alarmClock).
    internal fun setArgs(types: Array<Class<*>>, triggerAt: Long, listenerType: Class<*>, listener: Any): Array<Any?> {
        var longs = 0
        var strings = 0
        var ints = 0
        return Array(types.size) { i ->
            val type = types[i]
            when {
                type == String::class.java -> if (strings++ == 0) CALLING_PACKAGE else TAG
                type == Int::class.javaPrimitiveType -> if (ints++ == 0) ELAPSED_REALTIME_WAKEUP else FLAGS
                type == Long::class.javaPrimitiveType -> if (longs++ == 0) triggerAt else 0L
                type == listenerType -> listener
                else -> null
            }
        }
    }

    private fun setAlarm(seconds: Long) {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "alarm") as? IBinder ?: throw IllegalStateException("The alarm service isn't running.")
        val service = Class.forName("android.app.IAlarmManager\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder) ?: throw IllegalStateException("The alarm service isn't available.")
        val listenerType = Class.forName(LISTENER)
        val listener = Class.forName("$LISTENER\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, Listener(::wake))
        val set: Method = service.javaClass.methods.firstOrNull { it.name == "set" && listenerType in it.parameterTypes }
            ?: throw IllegalStateException("This Android version's alarm service has no set method with a listener.")
        val triggerAt = SystemClock.elapsedRealtime() + seconds * 1000
        set.invoke(service, *setArgs(set.parameterTypes, triggerAt, listenerType, listener!!))
    }
}
