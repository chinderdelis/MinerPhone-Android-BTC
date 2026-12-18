package com.minerphone.original.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressScriptTest {

    @Test
    fun decodesLegacyPublicKeyHashAddress() {
        val script = AddressScript.forAddress(
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        )
        assertArrayEquals(
            hex("76a91462e907b15cbf27d5425399ebf6f0fb50ebb88f18" +
                "88ac"),
            script
        )
    }

    @Test
    fun decodesBech32WitnessAddress() {
        val script = AddressScript.forAddress(
            "bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3"
        )
        assertArrayEquals(
            hex("00201863143c14c5166804bd19203356da136c985678cd4d27a1b8c6329604903262"),
            script
        )
    }

    @Test
    fun rejectsBadChecksum() {
        assertNull(
            AddressScript.forAddress("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb")
        )
        assertNull(
            AddressScript.forAddress(
                "bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv4"
            )
        )
    }

    @Test
    fun rejectsMixedCaseBech32() {
        assertNull(
            AddressScript.forAddress(
                "bc1Qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
            )
        )
    }

    @Test
    fun acceptsUsernameWithWorkerSuffix() {
        val script = AddressScript.forUsername(
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa.rig1"
        )
        assertArrayEquals(
            hex("76a91462e907b15cbf27d5425399ebf6f0fb50ebb88f18" +
                "88ac"),
            script
        )
    }

    @Test
    fun rejectsNonAddressUsername() {
        assertNull(AddressScript.forUsername("some-pool-account"))
        assertNull(AddressScript.forAddress(""))
    }

    private fun hex(text: String): ByteArray =
        ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
