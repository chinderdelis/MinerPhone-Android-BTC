package com.minerphone.original.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Sha256Test {
    @Test
    fun hashesEmptyInput() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.hash(ByteArray(0)).toHex()
        )
    }

    @Test
    fun hashesAbc() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hash("abc".toByteArray()).toHex()
        )
    }

    @Test
    fun doubleHashesAbc() {
        assertEquals(
            "4f8b42c22dd3729b519ba6f68d2da7cc5b2d606d05daed5ad5128cc03e6c6358",
            Sha256.hashd("abc".toByteArray()).toHex()
        )
    }

    @Test
    fun doubleHashDoesNotMutateInput() {
        val input = "minerphone".toByteArray()
        val copy = input.copyOf()
        Sha256.hashd(input)
        assertArrayEquals(copy, input)
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
