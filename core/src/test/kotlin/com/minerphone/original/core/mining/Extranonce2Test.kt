package com.minerphone.original.core.mining

import org.junit.Assert.assertEquals
import org.junit.Test

class Extranonce2Test {
    @Test
    fun padsToRequestedSize() {
        assertEquals("00000001", Extranonce2.encode(1, 4))
        assertEquals("1234", Extranonce2.encode(0x1234, 2))
    }

    @Test
    fun truncatesToRequestedSize() {
        assertEquals("34", Extranonce2.encode(0x1234, 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeValue() {
        Extranonce2.encode(-1, 4)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedField() {
        Extranonce2.encode(0, 9)
    }
}
