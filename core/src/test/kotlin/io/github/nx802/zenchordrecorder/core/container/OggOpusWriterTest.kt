package io.github.nx802.zenchordrecorder.core.container

import io.github.nx802.zenchordrecorder.core.testing.Ffmpeg
import io.github.nx802.zenchordrecorder.core.testing.MemorySink
import io.github.nx802.zenchordrecorder.core.testing.SyntheticOpus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OggOpusWriterTest {

    private fun write(packets: List<ByteArray>, close: Boolean = true): MemorySink {
        val sink = MemorySink()
        val writer = OggOpusWriter(sink, serial = 0x5A52, title = "20261130-113216")
        packets.forEach(writer::write)
        if (close) writer.close()
        return sink
    }

    @Test
    fun `左に440Hz右に1000Hzを符号化したパケットの列は_保存したファイルの左に440Hz右に1000Hzが入っている`() {
        val sink = write(SyntheticOpus.packets(100, leftHz = 440.0, rightHz = 1000.0))

        val decoded = Ffmpeg.decode(sink.bytes)

        assertEquals(2, decoded.channels)
        assertEquals(440, Ffmpeg.dominantHz(decoded.channel(0), from = 9600, length = 24000))
        assertEquals(1000, Ffmpeg.dominantHz(decoded.channel(1), from = 9600, length = 24000))
    }

    @Test
    fun `曲名を20261130-113216として書いたファイルは_TITLEが20261130-113216と読める`() {
        val sink = write(SyntheticOpus.packets(50))

        assertEquals("20261130-113216", Ffmpeg.title(sink.bytes))
    }

    @Test
    fun `50個の音声パケットを保存したファイルは_長さが1秒の48000サンプル毎チャンネルになる`() {
        val sink = write(SyntheticOpus.packets(50))

        assertEquals(48000, Ffmpeg.decode(sink.bytes).samplesPerChannel)
    }

    @Test
    fun `80バイトと300バイトのパケットが混じった50個は_そのまま格納され1秒分として再生できる`() {
        val packets = SyntheticOpus.packets(20) +
            SyntheticOpus.packets(10, bitrate = 120_000, startFrame = 20).onEach { check(it.size == 300) } +
            SyntheticOpus.packets(20, startFrame = 30)

        val sink = write(packets)

        assertEquals(48000, Ffmpeg.decode(sink.bytes).samplesPerChannel)
    }

    @Test
    fun `120個のパケットを書いて閉じる前に止まった場合_同期済みの内容から2秒分が再生できる`() {
        val sink = write(SyntheticOpus.packets(120), close = false)

        assertEquals(96000, Ffmpeg.decode(sink.syncedBytes).samplesPerChannel)
    }

    @Test
    fun `120個のパケットを書いて閉じたファイルは_同期済みで120個分の2秒400ミリ秒が再生できる`() {
        val sink = write(SyntheticOpus.packets(120))

        assertEquals(true, sink.closed)
        assertEquals(120 * 960, Ffmpeg.decode(sink.syncedBytes).samplesPerChannel)
    }
}
