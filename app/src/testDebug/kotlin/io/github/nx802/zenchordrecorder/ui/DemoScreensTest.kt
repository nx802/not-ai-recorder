package io.github.nx802.zenchordrecorder.ui

import io.github.nx802.zenchordrecorder.core.recording.RecorderState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DemoScreensTest {
    @Test
    fun `見本にはすべての状態の種類が含まれる`() {
        val kinds = DemoScreens.samples.values.map { kind(it.state) }.toSet()

        assertEquals(
            setOf(
                "Idle", "Connecting", "Connected", "Disconnected", "Starting",
                "Recording", "Stopping", "Saved", "Interrupted", "Failed",
            ),
            kinds,
        )
    }

    @Test
    fun `知らない見本の名前では見本を表示しない`() {
        assertNull(DemoScreens.find("nonexistent"))
    }

    /** 状態の種類。探している・接続しているは画面の表示が同じなので1つにまとめる。状態が増えるとここがコンパイルできなくなる。 */
    private fun kind(state: RecorderState): String = when (state) {
        RecorderState.Idle -> "Idle"
        RecorderState.Searching, RecorderState.Connecting -> "Connecting"
        RecorderState.Connected -> "Connected"
        RecorderState.Disconnected -> "Disconnected"
        RecorderState.Starting -> "Starting"
        is RecorderState.Recording -> "Recording"
        is RecorderState.Stopping -> "Stopping"
        is RecorderState.Saved -> "Saved"
        is RecorderState.Interrupted -> "Interrupted"
        is RecorderState.Failed -> "Failed"
    }
}
