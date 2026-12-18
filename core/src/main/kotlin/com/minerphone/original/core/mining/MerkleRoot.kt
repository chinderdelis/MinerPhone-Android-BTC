package com.minerphone.original.core.mining

import com.minerphone.original.core.crypto.Sha256

object MerkleRoot {
    fun compute(coinbase: ByteArray, branches: List<ByteArray>): ByteArray {
        var root = Sha256.hashd(coinbase)

        for (branch in branches) {
            require(branch.size == 32) { "merkle branch must be 32 bytes" }
            root = Sha256.hashd(root + branch)
        }

        return root
    }
}
