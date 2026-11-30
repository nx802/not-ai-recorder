package io.github.nx802.zenchordrecorder.core.container

import io.github.nx802.zenchordrecorder.core.testing.Ffmpeg
import io.github.nx802.zenchordrecorder.core.testing.MemorySink
import io.github.nx802.zenchordrecorder.core.testing.SyntheticOpus
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OpusTitleTest {

    /** 2 秒分を曲名 [title] で書いて閉じたファイル。 */
    private fun recorded(title: String = "20261130-113216"): ByteArray {
        val sink = MemorySink()
        val writer = OggOpusWriter(sink, serial = 0x5A52, title = title)
        SyntheticOpus.packets(100).forEach(writer::write)
        writer.close()
        return sink.bytes
    }

    /** 先頭の [OpusTitle.HEAD_BYTES] バイトだけを渡して書き直し、ファイル全体に当てる。 */
    private fun retitled(file: ByteArray, title: String): ByteArray {
        val patch = OpusTitle.rewrite(file.copyOf(minOf(file.size, OpusTitle.HEAD_BYTES)), title)
        return file.copyOf().also { patch.bytes.copyInto(it, patch.offset) }
    }

    /** ファイルの中の Ogg のページの範囲。ページの頭の欄から自分で数える。 */
    private fun pages(file: ByteArray): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var at = 0
        while (at < file.size) {
            val segments = file[at + 26].toInt() and 0xFF
            val body = (0 until segments).sumOf { file[at + 27 + it].toInt() and 0xFF }
            val end = at + 27 + segments + body
            ranges += at until end
            at = end
        }
        return ranges
    }

    @Test
    fun `曲名が20261130-113216の録音をテストに書き直した場合_TITLEがテストと読める`() {
        val file = retitled(recorded("20261130-113216"), "テスト")

        assertEquals("テスト", Ffmpeg.title(file))
    }

    @Test
    fun `曲名を書き直した録音は_ファイルの長さとOpusTagsより後ろの音声のバイト列が元のまま`() {
        val original = recorded()
        val audioStart = pages(original)[2].first

        val file = retitled(original, "20261130-113216_キラキラ星")

        assertEquals(original.size, file.size)
        assertArrayEquals(original.copyOfRange(audioStart, original.size), file.copyOfRange(audioStart, file.size))
        assertEquals(100 * 960, Ffmpeg.decode(file).samplesPerChannel)
    }

    @Test
    fun `曲名を書き直した録音のOpusTagsのページは_CRCを計算し直した値と一致する`() {
        val file = retitled(recorded(), "テスト")
        val page = file.copyOfRange(pages(file)[1].first, pages(file)[1].last + 1)

        val stored = ByteBuffer.wrap(page, 22, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val recomputed = OggCrc.of(page.copyOf().also { for (i in 22..25) it[i] = 0 })

        assertEquals(recomputed, stored)
    }

    @Test
    fun `UTF-8で1200バイトのあ400文字に書き直した場合_TITLEは文字の境目で切られたあ341文字になる`() {
        val file = retitled(recorded(), "あ".repeat(400))

        assertEquals("あ".repeat(341), Ffmpeg.title(file))
    }

    @Test
    fun `OpusTagsにvendorしか無い空きの無い録音は_書き直されず例外になる`() {
        val original = recorded()
        val tags = pages(original)[1]
        val old = vendorOnlyTagsPage(original.copyOfRange(tags.first, tags.last + 1))
        val file = original.copyOfRange(0, tags.first) + old + original.copyOfRange(tags.last + 1, original.size)

        assertThrows<IOException> { OpusTitle.rewrite(file.copyOf(OpusTitle.HEAD_BYTES), "テスト") }
    }

    /** 曲名と空きを入れる前の形の OpusTags のページ（vendor だけ、コメント 0 個）。頭の欄は [page] から写す。 */
    private fun vendorOnlyTagsPage(page: ByteArray): ByteArray {
        val vendor = "ZenchordRecorder".toByteArray(Charsets.UTF_8)
        val body = ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray(Charsets.US_ASCII)).putInt(vendor.size).put(vendor).putInt(0).array()
        val out = page.copyOf(27) + byteArrayOf(body.size.toByte()) + body
        out[26] = 1
        for (i in 22..25) out[i] = 0
        val crc = OggCrc.of(out)
        for (i in 0 until 4) out[22 + i] = (crc ushr (8 * i)).toByte()
        return out
    }
}
