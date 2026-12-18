package com.minerphone.original.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    @Test
    fun versionNameIsStable() {
        assertEquals("0.2.0-r2", AppVersion.NAME)
    }

    @Test
    fun displayNameIsStable() {
        assertEquals("MinerPhone R2", AppVersion.DISPLAY_NAME)
    }
}
