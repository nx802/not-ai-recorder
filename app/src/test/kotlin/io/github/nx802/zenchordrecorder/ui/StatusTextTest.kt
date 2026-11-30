package io.github.nx802.zenchordrecorder.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StatusTextTest {
    @Test
    fun `経過時間は時分秒で表される`() {
        assertEquals("02:30:15", StatusText.elapsed(9_015_000))
    }
}
