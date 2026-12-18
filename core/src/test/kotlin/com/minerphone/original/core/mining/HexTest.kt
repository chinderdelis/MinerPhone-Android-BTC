package com.minerphone.original.core.mining

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class HexTest {
    @Test
    fun decodesAndEncodes() {
        val bytes = Hex.decode("00ff10a5")
        assertArrayEquals(
            byteArrayOf(0x00, 0xff.toByte(), 0x10, 0xa5.toByte()),
            bytes
        )
        assertEquals("00ff10a5", Hex.encode(bytes))
    }

    @Test
    fun reversesByteOrder() {
        assertArrayEquals(
            byteArrayOf(0x04, 0x03, 0x02, 0x01),
            Hex.decodeReversed("01020304")
        )
    }

    @Test
    fun parsesUnsigned32BitValue() {
        assertEquals(0xffffffffL, Hex.uint32("ffffffff"))
        assertEquals(0x5f5e1000L, Hex.uint32("5f5e1000"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOddLength() {
        Hex.decode("abc")
    }
}
