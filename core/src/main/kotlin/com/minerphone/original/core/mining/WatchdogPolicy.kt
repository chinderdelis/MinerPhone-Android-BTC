package com.minerphone.original.core.mining

data class WatchdogConfig(
    val poolSilenceTimeoutMillis: Long = 600_000L,
    val hashStallTimeoutMillis: Long = 120_000L
)

data class WatchdogState(
    val poolConnected: Boolean,
    val mining: Boolean,
    val paused: Boolean,
    val lastPoolEventAtMillis: Long,
    val lastHashAtMillis: Long
)

sealed interface WatchdogAction {
    data object None : WatchdogAction

    data object ReconnectPool : WatchdogAction

    data object RestartMining : WatchdogAction
}

class WatchdogPolicy(
    private val config: WatchdogConfig = WatchdogConfig()
) {
    init {
        require(config.poolSilenceTimeoutMillis > 0) {
            "poolSilenceTimeoutMillis must be positive"
        }
        require(config.hashStallTimeoutMillis > 0) {
            "hashStallTimeoutMillis must be positive"
        }
    }

    fun evaluate(nowMillis: Long, state: WatchdogState): WatchdogAction {
        if (!state.poolConnected) {
            return WatchdogAction.None
        }

        if (nowMillis - state.lastPoolEventAtMillis >=
            config.poolSilenceTimeoutMillis
        ) {
            return WatchdogAction.ReconnectPool
        }

        if (state.mining &&
            !state.paused &&
            nowMillis - state.lastHashAtMillis >=
            config.hashStallTimeoutMillis
        ) {
            return WatchdogAction.RestartMining
        }

        return WatchdogAction.None
    }
}
