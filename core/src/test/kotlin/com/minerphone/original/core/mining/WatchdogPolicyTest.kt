package com.minerphone.original.core.mining

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchdogPolicyTest {
    private val policy = WatchdogPolicy(
        WatchdogConfig(
            poolSilenceTimeoutMillis = 10_000L,
            hashStallTimeoutMillis = 5_000L
        )
    )

    @Test
    fun healthySessionDoesNothing() {
        val action = policy.evaluate(
            nowMillis = 1_000L,
            state = state(
                lastPoolEventAtMillis = 500L,
                lastHashAtMillis = 500L
            )
        )

        assertEquals(WatchdogAction.None, action)
    }

    @Test
    fun silentPoolReconnects() {
        val action = policy.evaluate(
            nowMillis = 11_000L,
            state = state(
                lastPoolEventAtMillis = 0L,
                lastHashAtMillis = 10_000L
            )
        )

        assertEquals(WatchdogAction.ReconnectPool, action)
    }

    @Test
    fun stalledHashingRestartsMining() {
        val action = policy.evaluate(
            nowMillis = 6_000L,
            state = state(
                lastPoolEventAtMillis = 5_000L,
                lastHashAtMillis = 0L
            )
        )

        assertEquals(WatchdogAction.RestartMining, action)
    }

    @Test
    fun pausedMiningDoesNotRestart() {
        val action = policy.evaluate(
            nowMillis = 6_000L,
            state = state(
                lastPoolEventAtMillis = 5_000L,
                lastHashAtMillis = 0L,
                paused = true
            )
        )

        assertEquals(WatchdogAction.None, action)
    }

    @Test
    fun disconnectedPoolIsIgnored() {
        val action = policy.evaluate(
            nowMillis = 60_000L,
            state = state(
                poolConnected = false,
                lastPoolEventAtMillis = 0L,
                lastHashAtMillis = 0L
            )
        )

        assertEquals(WatchdogAction.None, action)
    }

    @Test
    fun poolSilenceTakesPrecedenceOverHashStall() {
        val action = policy.evaluate(
            nowMillis = 20_000L,
            state = state(
                lastPoolEventAtMillis = 0L,
                lastHashAtMillis = 0L
            )
        )

        assertEquals(WatchdogAction.ReconnectPool, action)
    }

    private fun state(
        poolConnected: Boolean = true,
        mining: Boolean = true,
        paused: Boolean = false,
        lastPoolEventAtMillis: Long,
        lastHashAtMillis: Long
    ) = WatchdogState(
        poolConnected = poolConnected,
        mining = mining,
        paused = paused,
        lastPoolEventAtMillis = lastPoolEventAtMillis,
        lastHashAtMillis = lastHashAtMillis
    )
}
