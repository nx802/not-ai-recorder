package io.github.nx802.zenchordrecorder.core.recording

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AutoConnectTest {
    @Test
    fun `通話用の接続に_Zenchord_One_がある未接続の状態では接続が始まる`() {
        assertEquals(AutoConnect.CONNECT, AutoConnect.decide(listOf("Zenchord One"), RecorderState.Idle))
    }

    @Test
    fun `通話用の接続に_Zenchord_が無い状態では接続が始まらない`() {
        assertEquals(AutoConnect.NOT_ON_PHONE, AutoConnect.decide(listOf("Galaxy Buds2 Pro"), RecorderState.Idle))
    }

    @Test
    fun `通話用の接続が一つも無い状態では接続が始まらない`() {
        assertEquals(AutoConnect.NOT_ON_PHONE, AutoConnect.decide(emptyList(), RecorderState.Idle))
    }

    @Test
    fun `中断の状態で画面が前に戻り通話用の接続に_Zenchord_One_があると接続が始まる`() {
        val interrupted = RecorderState.Interrupted("20261129-101500.opus", packets = 120)

        assertEquals(AutoConnect.CONNECT, AutoConnect.decide(listOf("Zenchord One"), interrupted))
    }
}
