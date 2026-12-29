package com.example.evkgnssreceiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttReconnectScheduleTest {
    private val pending = mutableListOf<Pair<Runnable, Long>>()
    private var attempts = 0
    private val retry = MqttReconnectSchedule(
        postDelayed = { task, delay -> pending.add(task to delay) },
        removeCallbacks = { task -> pending.removeAll { it.first === task } }
    ) { attempts++ }

    @Test
    fun everyFailureSchedulesOneRetryAfterTwoSeconds() {
        repeat(10) {
            retry.schedule()
            assertEquals(2_000L, pending.single().second)
            pending.removeAt(0).first.run()
        }
        assertEquals(10, attempts)
    }

    @Test
    fun reschedulingReplacesPendingRetryAndResetCancelsIt() {
        retry.schedule()
        retry.schedule()
        assertEquals(1, pending.size)
        retry.reset()
        assertTrue(pending.isEmpty())
        assertEquals(0, attempts)
    }
}
