package io.github.nx802.zenchordrecorder.core.recording

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class RecordingNamesTest {
    private val start = LocalDateTime.of(2026, 11, 28, 9, 5, 7)

    @Test
    fun `2026年11月28日9時5分7秒に始めた録音は_20261128-090507の名前になる`() {
        assertEquals("20261128-090507.opus", RecordingNames.forStart(start) { false })
    }

    @Test
    fun `同じ秒の録音がすでにある場合は_名前に-2が付く`() {
        val existing = setOf("20261128-090507.opus")

        assertEquals("20261128-090507-2.opus", RecordingNames.forStart(start) { it in existing })
    }
}
