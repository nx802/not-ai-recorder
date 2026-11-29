package io.github.nx802.zenchordrecorder.core.testing

import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusBandwidth
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusMode
import kotlin.math.PI
import kotlin.math.sin

/**
 * テスト用の合成音声。左右で周波数の違う正弦波を、イヤホンが送るのと同じ形式の Opus パケットに符号化する
 * （docs/protocol.md「Opus パケットの中身」: 先頭バイト 0xBC = CELT のみ・広帯域・20 ms・ステレオ、80 バイト = 32 kbit/s）。
 * 実機で録った音声は使わない。
 */
object SyntheticOpus {
    const val SAMPLE_RATE = 48_000
    const val FRAME_SAMPLES = 960
    const val OBSERVED_TOC = 0xBC
    const val OBSERVED_LENGTH = 80

    /** [count] 個のパケット。[bitrate] が 32000 なら観測と同じ 80 バイトになる。 */
    fun packets(count: Int, leftHz: Double = 440.0, rightHz: Double = 1000.0, bitrate: Int = 32_000, startFrame: Int = 0): List<ByteArray> {
        val encoder = OpusEncoder(SAMPLE_RATE, 2, OpusApplication.OPUS_APPLICATION_RESTRICTED_LOWDELAY).apply {
            setForceMode(OpusMode.MODE_CELT_ONLY)
            setBandwidth(OpusBandwidth.OPUS_BANDWIDTH_WIDEBAND)
            setUseVBR(false)
            setBitrate(bitrate)
        }
        val pcm = ShortArray(FRAME_SAMPLES * 2)
        val out = ByteArray(1275)
        return (startFrame until startFrame + count).map { frame ->
            for (i in 0 until FRAME_SAMPLES) {
                val t = (frame * FRAME_SAMPLES + i).toDouble() / SAMPLE_RATE
                pcm[2 * i] = (8000 * sin(2 * PI * leftHz * t)).toInt().toShort()
                pcm[2 * i + 1] = (8000 * sin(2 * PI * rightHz * t)).toInt().toShort()
            }
            val length = encoder.encode(pcm, 0, FRAME_SAMPLES, out, 0, out.size)
            out.copyOf(length).also {
                check(it[0].toInt() and 0xFF == OBSERVED_TOC) { "TOC が観測と違う: ${it[0]}" }
                if (bitrate == 32_000) check(it.size == OBSERVED_LENGTH) { "長さが観測と違う: ${it.size}" }
            }
        }
    }

    /** 音声の通知（docs/protocol.md「通知の形」）に包む。 */
    fun notification(packet: ByteArray): ByteArray =
        "*DEV#stream#${packet.size}#${packet.size}#".toByteArray(Charsets.US_ASCII) + packet
}
