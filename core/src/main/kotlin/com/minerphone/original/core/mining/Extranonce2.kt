package com.minerphone.original.core.mining

object Extranonce2 {
    fun encode(value: Long, sizeBytes: Int): String {
        require(sizeBytes in 1..8) { "sizeBytes must be in 1..8" }
        require(value >= 0) { "value must be non-negative" }

        val bits = sizeBytes * 8
        val mask = if (bits == 64) -1L else (1L shl bits) - 1L
        return (value and mask).toString(16).padStart(sizeBytes * 2, '0')
    }
}
