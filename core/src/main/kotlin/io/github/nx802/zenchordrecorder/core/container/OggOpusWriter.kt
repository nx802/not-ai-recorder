package io.github.nx802.zenchordrecorder.core.container

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * 受け取った Opus パケットを復号せずに Ogg Opus（RFC 7845）として書き出す（docs/design.md「保存形式」）。
 *
 * 1 ページに 1 秒分を入れ、ページを書くたびに同期する。閉じずに止まっても、同期した最後のページまで再生できる。
 */
class OggOpusWriter(
    private val sink: RecordingSink,
    private val serial: Int,
    vendor: String = "ZenchordRecorder",
) {
    private val pending = mutableListOf<ByteArray>()
    private var pendingSamples = 0
    private var pendingSegments = 0
    private var granule = 0L
    private var sequence = 0
    private var closed = false

    /** 格納したサンプル数（1 チャンネルあたり）。 */
    val samples: Long get() = granule + pendingSamples

    init {
        writePage(listOf(opusHead()), granule = 0, flags = FLAG_BOS)
        writePage(listOf(opusTags(vendor)), granule = 0, flags = 0)
        sink.sync()
    }

    @Throws(IOException::class)
    fun write(packet: ByteArray) {
        check(!closed) { "閉じた後に書いた" }
        if (pendingSegments + segmentsOf(packet) > MAX_SEGMENTS) flush(flags = 0)
        pending += packet
        pendingSamples += OpusPacket.samples(packet)
        pendingSegments += segmentsOf(packet)
        if (pendingSamples >= SAMPLES_PER_PAGE) flush(flags = 0)
    }

    /** 残りを書き（ページを書くと同期する）、閉じる。書き込みに失敗しても書き込み先は閉じる。 */
    @Throws(IOException::class)
    fun close() {
        if (closed) return
        closed = true
        try {
            flush(flags = FLAG_EOS)
        } finally {
            sink.close()
        }
    }

    private fun flush(flags: Int) {
        if (pending.isEmpty()) return
        granule += pendingSamples
        val packets = pending.toList()
        pending.clear()
        pendingSamples = 0
        pendingSegments = 0
        writePage(packets, granule, flags)
        sink.sync()
    }

    private fun writePage(packets: List<ByteArray>, granule: Long, flags: Int) {
        val lacing = ByteArrayOutputStream()
        for (p in packets) {
            repeat(p.size / 255) { lacing.write(255) }
            lacing.write(p.size % 255)
        }
        val segments = lacing.toByteArray()
        val bodySize = packets.sumOf { it.size }
        val page = ByteArray(HEADER_SIZE + segments.size + bodySize)
        "OggS".toByteArray(Charsets.US_ASCII).copyInto(page, 0)
        page[4] = 0 // version
        page[5] = flags.toByte()
        putLong(page, 6, granule)
        putInt(page, 14, serial)
        putInt(page, 18, sequence++)
        // 22..25 は CRC。0 のまま計算してから入れる
        page[26] = segments.size.toByte()
        segments.copyInto(page, HEADER_SIZE)
        var offset = HEADER_SIZE + segments.size
        for (p in packets) {
            p.copyInto(page, offset)
            offset += p.size
        }
        putInt(page, 22, OggCrc.of(page))
        sink.write(page)
    }

    private fun opusHead(): ByteArray {
        val head = ByteArray(19)
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(head, 0)
        head[8] = 1 // version
        head[9] = 2 // チャンネル数
        putShort(head, 10, 0) // pre-skip
        putInt(head, 12, 0) // 入力のサンプルレート（不明）
        putShort(head, 16, 0) // 出力ゲイン
        head[18] = 0 // チャンネルマッピング
        return head
    }

    private fun opusTags(vendor: String): ByteArray {
        val v = vendor.toByteArray(Charsets.UTF_8)
        val tags = ByteArray(8 + 4 + v.size + 4)
        "OpusTags".toByteArray(Charsets.US_ASCII).copyInto(tags, 0)
        putInt(tags, 8, v.size)
        v.copyInto(tags, 12)
        putInt(tags, 12 + v.size, 0) // コメントの数
        return tags
    }

    private fun segmentsOf(packet: ByteArray) = packet.size / 255 + 1

    private companion object {
        const val HEADER_SIZE = 27
        const val MAX_SEGMENTS = 255
        const val SAMPLES_PER_PAGE = 48_000
        const val FLAG_BOS = 0x02
        const val FLAG_EOS = 0x04

        fun putShort(b: ByteArray, at: Int, v: Int) {
            b[at] = v.toByte()
            b[at + 1] = (v ushr 8).toByte()
        }

        fun putInt(b: ByteArray, at: Int, v: Int) {
            for (i in 0 until 4) b[at + i] = (v ushr (8 * i)).toByte()
        }

        fun putLong(b: ByteArray, at: Int, v: Long) {
            for (i in 0 until 8) b[at + i] = (v ushr (8 * i)).toByte()
        }
    }
}

/** Ogg のページの CRC-32（多項式 0x04C11DB7、初期値 0、反転なし）。 */
internal object OggCrc {
    private val table = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    fun of(bytes: ByteArray): Int {
        var crc = 0
        for (b in bytes) crc = (crc shl 8) xor table[((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        return crc
    }
}

/** Opus パケットの TOC からサンプル数（48 kHz、1 チャンネルあたり）を求める（RFC 6716 §3.1）。 */
object OpusPacket {
    fun samples(packet: ByteArray): Int {
        if (packet.isEmpty()) return 0
        val toc = packet[0].toInt() and 0xFF
        val frames = when (toc and 0x03) {
            0 -> 1
            1, 2 -> 2
            else -> if (packet.size < 2) 0 else packet[1].toInt() and 0x3F
        }
        return frames * frameSamples(toc ushr 3)
    }

    private fun frameSamples(config: Int): Int = when {
        config < 12 -> intArrayOf(480, 960, 1920, 2880)[config % 4] // SILK: 10・20・40・60 ms
        config < 16 -> intArrayOf(480, 960)[config % 2] // Hybrid: 10・20 ms
        else -> intArrayOf(120, 240, 480, 960)[config % 4] // CELT: 2.5・5・10・20 ms
    }
}
