package io.github.nx802.zenchordrecorder.core.testing

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.cos

/** 保存したファイルを、アプリとは別の実装（ffmpeg）で読んで確かめる（docs/design.md「Opus の復号」）。 */
object Ffmpeg {
    class Decoded(val channels: Int, private val interleaved: ShortArray) {
        val samplesPerChannel: Int get() = interleaved.size / channels
        fun channel(index: Int): ShortArray = ShortArray(samplesPerChannel) { interleaved[it * channels + index] }
    }

    fun decode(fileBytes: ByteArray): Decoded {
        val file = Files.createTempFile("zr-", ".opus").toFile()
        try {
            file.writeBytes(fileBytes)
            val channels = run("ffprobe", "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=channels",
                "-of", "default=noprint_wrappers=1:nokey=1", file.path).decodeToString().trim().toInt()
            val pcm = run("ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", file.path, "-f", "s16le", "-acodec", "pcm_s16le", "-")
            val shorts = ShortArray(pcm.size / 2)
            ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            return Decoded(channels, shorts)
        } finally {
            file.delete()
        }
    }

    /** ffprobe が読んだ曲名（Ogg Opus では OpusTags の TITLE）。無ければ空。 */
    fun title(fileBytes: ByteArray): String {
        val file = Files.createTempFile("zr-", ".opus").toFile()
        try {
            file.writeBytes(fileBytes)
            return run("ffprobe", "-v", "error", "-select_streams", "a:0", "-show_entries", "stream_tags=title",
                "-of", "default=noprint_wrappers=1:nokey=1", file.path).decodeToString().trim()
        } finally {
            file.delete()
        }
    }

    private fun run(vararg command: String): ByteArray {
        val process = try {
            ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.PIPE).start()
        } catch (e: java.io.IOException) {
            throw AssertionError("${command[0]} が見つかりません。テストには ffmpeg が要ります（README.md）", e)
        }
        val out = process.inputStream.readBytes()
        val err = process.errorStream.readBytes().decodeToString()
        val code = process.waitFor()
        if (code != 0 || err.isNotBlank()) throw AssertionError("${command[0]} が失敗しました（$code）: $err")
        return out
    }

    /** 100〜4000 Hz を 20 Hz おきに調べ、いちばん強い周波数を返す。 */
    fun dominantHz(samples: ShortArray, from: Int, length: Int, sampleRate: Int = 48_000): Int =
        (100..4000 step 20).maxBy { hz -> power(samples, from, length, hz.toDouble(), sampleRate) }

    // Goertzel
    private fun power(samples: ShortArray, from: Int, length: Int, hz: Double, sampleRate: Int): Double {
        val k = 2 * cos(2 * PI * hz / sampleRate)
        var s1 = 0.0
        var s2 = 0.0
        for (i in from until from + length) {
            val s0 = samples[i] + k * s1 - s2
            s2 = s1
            s1 = s0
        }
        return s1 * s1 + s2 * s2 - k * s1 * s2
    }
}
