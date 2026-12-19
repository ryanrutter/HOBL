// Copyright (c) Microsoft. All rights reserved.
// Licensed under the MIT license. See LICENSE file in the project root for full license information.

package com.microsoft.hobl.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class WakeToolTest {
    private class PendingIntent
    private class WorkSource
    private class AlarmClockInfo
    private class AlarmListener

    @Test
    fun fillsTheAlarmManagerSetSignature() {
        // set(String callingPackage, int type, long triggerAtTime, long windowLength, long interval, int flags,
        //     PendingIntent operation, IAlarmListener listener, String listenerTag, WorkSource workSource,
        //     AlarmClockInfo alarmClock)
        val listenerType = AlarmListener::class.java
        val listener = Any()
        val types = arrayOf(String::class.java, Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!,
            Long::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
            PendingIntent::class.java, listenerType, String::class.java, WorkSource::class.java, AlarmClockInfo::class.java)
        val args = WakeTool.setArgs(types, 123_456L, listenerType, listener)
        assertEquals("com.android.shell", args[0])
        assertEquals(2, args[1])          // ELAPSED_REALTIME_WAKEUP
        assertEquals(123_456L, args[2])   // trigger time
        assertEquals(0L, args[3])         // exact: no window
        assertEquals(0L, args[4])         // no repeat
        assertEquals(5, args[5])          // FLAG_STANDALONE | FLAG_ALLOW_WHILE_IDLE
        assertNull(args[6])               // no PendingIntent
        assertSame(listener, args[7])
        assertEquals("hobl_standby_wake", args[8])
        assertNull(args[9])
        assertNull(args[10])
    }
}
