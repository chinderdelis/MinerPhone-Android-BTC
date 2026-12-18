package com.minerphone.original.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletQrParserTest {

    private val legacy = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
    private val bech32 = "bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3"

    @Test
    fun acceptsBareLegacyAddress() {
        assertEquals(legacy, WalletQrParser.extractWallet(legacy))
    }

    @Test
    fun acceptsBareBech32Address() {
        assertEquals(bech32, WalletQrParser.extractWallet(bech32))
    }

    @Test
    fun acceptsAddressWithWorkerSuffix() {
        assertEquals(
            "$legacy.rig1",
            WalletQrParser.extractWallet("$legacy.rig1")
        )
    }

    @Test
    fun extractsFromBip21Uri() {
        assertEquals(
            legacy,
            WalletQrParser.extractWallet(
                "BITCOIN:$legacy?amount=0.001&label=Test"
            )
        )
        assertEquals(
            bech32,
            WalletQrParser.extractWallet("bitcoin:$bech32?amount=1")
        )
    }

    @Test
    fun extractsFromJsonPayload() {
        assertEquals(
            legacy,
            WalletQrParser.extractWallet(
                "{\"pool\":\"public-pool.io\",\"wallet\":\"$legacy\"}"
            )
        )
        assertEquals(
            bech32,
            WalletQrParser.extractWallet("{\"address\": \"$bech32\"}")
        )
    }

    @Test
    fun extractsFromPlainText() {
        assertEquals(
            legacy,
            WalletQrParser.extractWallet("Pay to $legacy, thanks")
        )
    }

    @Test
    fun rejectsInvalidInput() {
        assertNull(WalletQrParser.extractWallet(null))
        assertNull(WalletQrParser.extractWallet("   "))
        assertNull(
            WalletQrParser.extractWallet(
                "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb"
            )
        )
        assertNull(WalletQrParser.extractWallet("some-pool-account"))
        assertNull(
            WalletQrParser.extractWallet(
                "monero:4AdUndXHHZ6cfufTMvppY6JwXNouMBzSkbLYfpAV5Usx3skxNgYeYTRj5UzqtReoS44qo9mtmXCqY45DJ852K5Juv44V"
            )
        )
    }
}
