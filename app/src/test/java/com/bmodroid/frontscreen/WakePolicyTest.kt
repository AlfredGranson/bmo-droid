package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WakePolicyTest {

    private val interval = 30_000L

    @Test
    fun `wakes immediately when nothing has been woken yet`() {
        val action = WakePolicy.next(
            enabled = true,
            lastWakeAtMillis = null,
            nowMillis = 1_000L,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Wake, action)
    }

    @Test
    fun `stays idle while the switch is off`() {
        val action = WakePolicy.next(
            enabled = false,
            lastWakeAtMillis = null,
            nowMillis = 1_000L,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Idle, action)
    }

    @Test
    fun `stays idle before the refresh interval elapses`() {
        val action = WakePolicy.next(
            enabled = true,
            lastWakeAtMillis = 1_000L,
            nowMillis = 1_000L + interval - 1,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Idle, action)
    }

    @Test
    fun `wakes exactly on the refresh boundary`() {
        val action = WakePolicy.next(
            enabled = true,
            lastWakeAtMillis = 1_000L,
            nowMillis = 1_000L + interval,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Wake, action)
    }

    @Test
    fun `wakes once the interval is well past`() {
        val action = WakePolicy.next(
            enabled = true,
            lastWakeAtMillis = 1_000L,
            nowMillis = 1_000L + interval * 10,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Wake, action)
    }

    @Test
    fun `recovers instead of wedging if the clock moves backwards`() {
        val action = WakePolicy.next(
            enabled = true,
            lastWakeAtMillis = 50_000L,
            nowMillis = 10_000L,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Wake, action)
    }

    @Test
    fun `disabled wins even when a wake is overdue`() {
        val action = WakePolicy.next(
            enabled = false,
            lastWakeAtMillis = 1_000L,
            nowMillis = 1_000L + interval * 10,
            refreshIntervalMillis = interval,
        )

        assertEquals(WakeAction.Idle, action)
    }

    @Test
    fun `rejects a non-positive refresh interval`() {
        assertThrows(IllegalArgumentException::class.java) {
            WakePolicy.next(
                enabled = true,
                lastWakeAtMillis = null,
                nowMillis = 0L,
                refreshIntervalMillis = 0L,
            )
        }
    }
}
