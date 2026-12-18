package com.minerphone.original.service

import android.content.Context

/** Whether mining was running, so that a reboot can restore it. */
object ServiceState {
    fun wasMining(context: Context): Boolean =
        preferences(context).getBoolean(KEY, false)

    fun setMining(context: Context, mining: Boolean) {
        preferences(context).edit().putBoolean(KEY, mining).apply()
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("service-state", Context.MODE_PRIVATE)

    private const val KEY = "mining"
}
