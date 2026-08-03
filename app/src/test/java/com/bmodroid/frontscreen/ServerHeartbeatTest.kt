package com.bmodroid.frontscreen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerHeartbeatTest {

    private val now = 1_000_000L

    @Test
    fun `a recent heartbeat means alive`() {
        assertTrue(ServerHeartbeat.isAlive((now - 500).toString(), now))
    }

    @Test
    fun `a heartbeat right at the freshness bound is still alive`() {
        assertTrue(ServerHeartbeat.isAlive((now - ServerHeartbeat.FRESH_MILLIS).toString(), now))
    }

    @Test
    fun `a stale heartbeat means dead`() {
        assertFalse(ServerHeartbeat.isAlive((now - ServerHeartbeat.FRESH_MILLIS - 1).toString(), now))
    }

    @Test
    fun `a missing or unparseable heartbeat means dead`() {
        assertFalse(ServerHeartbeat.isAlive(null, now))
        assertFalse(ServerHeartbeat.isAlive("", now))
        assertFalse(ServerHeartbeat.isAlive("not-a-number", now))
    }

    @Test
    fun `a future heartbeat is treated as alive rather than dead`() {
        assertTrue(ServerHeartbeat.isAlive((now + 10_000).toString(), now))
    }
}
