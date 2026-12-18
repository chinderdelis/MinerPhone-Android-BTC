package com.minerphone.original.core.mining

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoncePartitionerTest {
    @Test
    fun workersUseDisjointResidueClasses() {
        val workers = (0 until 4).map { NoncePartitioner(it, 4) }
        val nonces = workers.map { worker ->
            (0 until 8).map { sequence -> worker.nonceAt(sequence.toLong()) }
        }

        assertEquals(listOf(0L, 4L, 8L, 12L, 16L, 20L, 24L, 28L), nonces[0])
        assertEquals(listOf(1L, 5L, 9L, 13L, 17L, 21L, 25L, 29L), nonces[1])
        assertEquals(listOf(2L, 6L, 10L, 14L, 18L, 22L, 26L, 30L), nonces[2])
        assertEquals(listOf(3L, 7L, 11L, 15L, 19L, 23L, 27L, 31L), nonces[3])

        val flattened = nonces.flatten()
        assertEquals(flattened.size, flattened.toSet().size)
    }

    @Test
    fun sequenceRoundTrips() {
        val worker = NoncePartitioner(3, 7)
        for (sequence in 0L until 1000L) {
            assertEquals(sequence, worker.sequenceOf(worker.nonceAt(sequence)))
        }
    }

    @Test
    fun foreignNonceReturnsNull() {
        val worker = NoncePartitioner(1, 4)
        assertNull(worker.sequenceOf(0L))
        assertNull(worker.sequenceOf(2L))
        assertNull(worker.sequenceOf(3L))
    }

    @Test
    fun wrapsAtUint32Boundary() {
        val worker = NoncePartitioner(1, 2)
        assertEquals(0xffffffffL, worker.nonceAt(0x7fffffffL))
        assertEquals(1L, worker.nonceAt(0x80000000L))
    }
}
