package com.minerphone.original.core.mining

import com.minerphone.original.core.stratum.StratumJob
import java.math.BigInteger

class MiningJob private constructor(
    val source: StratumJob,
    val extranonce1: String,
    val extranonce2: String,
    val coinbase: ByteArray,
    val merkleRoot: ByteArray,
    val header: ByteArray,
    val target: BigInteger,
    val networkTarget: BigInteger
) {
    val jobId: String
        get() = source.jobId

    val networkTime: String
        get() = source.networkTime

    val targetBytes: ByteArray = Target.toBytes(target)

    fun headerWithNonce(nonce: Long): ByteArray {
        val result = header.copyOf()
        BitcoinHeader.setNonce(result, nonce)
        return result
    }

    fun accepts(hash: ByteArray): Boolean = Target.isMetBy(hash, target)

    fun isBlockCandidate(hash: ByteArray): Boolean =
        Target.isMetBy(hash, networkTarget)

    companion object {
        fun from(
            job: StratumJob,
            extranonce1: String,
            extranonce2: String,
            target: BigInteger
        ): MiningJob {
            val coinbase = Hex.decode(job.coinbase1) +
                Hex.decode(extranonce1) +
                Hex.decode(extranonce2) +
                Hex.decode(job.coinbase2)

            val merkleRoot = MerkleRoot.compute(
                coinbase,
                job.merkleBranches.map(Hex::decode)
            )

            val header = BitcoinHeader.build(
                version = Hex.uint32(job.version).toInt(),
                previousHash = stratumPreviousHash(job.previousHash),
                merkleRoot = merkleRoot,
                time = Hex.uint32(job.networkTime),
                bits = Hex.uint32(job.networkBits),
                nonce = 0L
            )

            return MiningJob(
                source = job,
                extranonce1 = extranonce1,
                extranonce2 = extranonce2,
                coinbase = coinbase,
                merkleRoot = merkleRoot,
                header = header,
                target = target,
                networkTarget = Target.fromCompact(
                    Hex.uint32(job.networkBits)
                )
            )
        }

        fun nonceHex(nonce: Long): String =
            (nonce and 0xffffffffL).toString(16).padStart(8, '0')

        private fun stratumPreviousHash(value: String): ByteArray {
            val bytes = Hex.decode(value)
            require(bytes.size == 32) { "previousHash must be 32 bytes" }

            for (offset in 0 until bytes.size step 4) {
                val first = bytes[offset]
                val second = bytes[offset + 1]
                bytes[offset] = bytes[offset + 3]
                bytes[offset + 1] = bytes[offset + 2]
                bytes[offset + 2] = second
                bytes[offset + 3] = first
            }

            return bytes
        }
    }
}
