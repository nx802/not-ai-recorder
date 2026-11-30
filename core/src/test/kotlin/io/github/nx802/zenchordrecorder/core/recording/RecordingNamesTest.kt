package io.github.nx802.zenchordrecorder.core.recording

import io.github.nx802.zenchordrecorder.core.testing.FakeSavedRecordings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class RecordingNamesTest {
    private val start = LocalDateTime.of(2026, 11, 28, 9, 5, 7)
    private val saved = "20261130-094700.opus"

    @Test
    fun `2026年11月28日9時5分7秒に始めた録音は_20261128-090507の名前になる`() {
        assertEquals("20261128-090507.opus", RecordingNames.forStart(start) { false })
    }

    @Test
    fun `同じ秒の録音がすでにある場合は_名前に-2が付く`() {
        val existing = setOf("20261128-090507.opus")

        assertEquals("20261128-090507-2.opus", RecordingNames.forStart(start) { it in existing })
    }

    /** 既定の名前で保存した録音を、保存先にほかの録音 [others] がある状態で [input] に改名する。保存先に残った名前も確かめる。 */
    private fun renameTo(input: String, vararg others: String): Renamed {
        val folder = FakeSavedRecordings(saved, *others)
        val result = RecordingNames.rename(folder, saved, input)
        assertEquals(setOf(result.fileName, *others), folder.names)
        return result
    }

    @Test
    fun `入力が空なら既定の名前で保存される`() {
        assertEquals(Renamed("20261130-094700.opus", failed = false), renameTo(""))
    }

    @Test
    fun `入力した名前に拡張子が付く`() {
        assertEquals(Renamed("会議メモ.opus", failed = false), renameTo("会議メモ"))
    }

    @Test
    fun `入力の末尾の_opus_は二重にならない`() {
        assertEquals(Renamed("会議メモ.opus", failed = false), renameTo("会議メモ.opus"))
    }

    @Test
    fun `ファイル名に使えない文字は下線になる`() {
        assertEquals(Renamed("A社_打合せ_1.opus", failed = false), renameTo("A社/打合せ:1"))
    }

    @Test
    fun `前後の空白は取り除かれる`() {
        assertEquals(Renamed("会議メモ.opus", failed = false), renameTo("  会議メモ  "))
    }

    @Test
    fun `同じ名前があると_2_が付く`() {
        assertEquals(Renamed("会議メモ-2.opus", failed = false), renameTo("会議メモ", "会議メモ.opus"))
    }

    @Test
    fun `改名に失敗しても録音は既定の名前で残る`() {
        val folder = FakeSavedRecordings(saved, failToRename = true)

        val result = RecordingNames.rename(folder, saved, "会議メモ")

        assertEquals(Renamed("20261130-094700.opus", failed = true), result)
        assertEquals(setOf("20261130-094700.opus"), folder.names)
    }
}
