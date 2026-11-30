package io.github.nx802.zenchordrecorder.core.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BatteryTest {
    @Test
    fun `残量90は満タンの段になる`() {
        assertEquals(BatteryTier.FULL, BatteryTier.of(90))
    }

    @Test
    fun `残量89は中くらいの段になる`() {
        assertEquals(BatteryTier.MID, BatteryTier.of(89))
    }

    @Test
    fun `残量30は中くらいの段になる`() {
        assertEquals(BatteryTier.MID, BatteryTier.of(30))
    }

    @Test
    fun `残量29は低い段で赤になる`() {
        assertEquals(BatteryTier.LOW, BatteryTier.of(29))
    }

    @Test
    fun `残量1は低い段で赤になる`() {
        assertEquals(BatteryTier.LOW, BatteryTier.of(1))
    }

    @Test
    fun `残量0は残量なしになる`() {
        assertEquals(BatteryTier.NONE, BatteryTier.of(0))
    }
}
