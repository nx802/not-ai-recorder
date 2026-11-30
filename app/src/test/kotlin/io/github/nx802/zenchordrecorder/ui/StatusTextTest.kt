package io.github.nx802.zenchordrecorder.ui

import io.github.nx802.zenchordrecorder.R
import io.github.nx802.zenchordrecorder.core.recording.Failure
import io.github.nx802.zenchordrecorder.core.recording.RecorderState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StatusTextTest {
    @Test
    fun `経過時間は時分秒で表される`() {
        assertEquals("02:30:15", StatusText.elapsed(9_015_000))
    }

    @Test
    fun `見つからない失敗では録音状態がConnection_failedで理由は補助に出る`() {
        val state = RecorderState.Failed(Failure.DEVICE_NOT_FOUND, fileName = null, connected = false)

        assertEquals(R.string.connection_failed, StatusText.title(state))
        assertEquals(listOf(Aux.Text(R.string.failure_device_not_found)), StatusText.aux(state))
    }

    @Test
    fun `接続中の保存失敗では録音状態がRecording_failedで理由と保存済みが補助に出る`() {
        val state = RecorderState.Failed(Failure.CANNOT_SAVE, fileName = "20261130-101500.opus", connected = true)

        assertEquals(R.string.state_failed, StatusText.title(state))
        assertEquals(
            listOf(Aux.Text(R.string.failure_cannot_save), Aux.Text(R.string.state_failed_kept)),
            StatusText.aux(state),
        )
    }

    @Test
    fun `中断では録音状態がInterruptedで保存済みは補助に出る`() {
        val state = RecorderState.Interrupted("20261130-101500.opus", packets = 120)

        assertEquals(R.string.state_interrupted, StatusText.title(state))
        assertEquals(listOf(Aux.Text(R.string.state_failed_kept), Aux.Packets(120)), StatusText.aux(state))
    }
}
