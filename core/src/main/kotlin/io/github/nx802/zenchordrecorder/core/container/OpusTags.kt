package io.github.nx802.zenchordrecorder.core.container

/**
 * OpusTags のパケット（RFC 7845 §5.2）。コメントは曲名（TITLE）と埋め草（ZRPAD）の2つ。
 *
 * 曲名と埋め草を合わせて [TEXT_BYTES] バイトにし、パケットの長さを vendor だけで決まる固定の大きさにする。
 * 改名のときに、ページのバイト長を変えずに曲名を書き直すため（docs/design.md「保存形式」）。
 */
internal object OpusTags {
    /** 曲名と埋め草を合わせた UTF-8 のバイト数。曲名はこれより長くならない。 */
    const val TEXT_BYTES = 1024

    private val MAGIC = "OpusTags".toByteArray(Charsets.US_ASCII)
    private val TITLE = "TITLE=".toByteArray(Charsets.US_ASCII)
    private val PAD = "ZRPAD=".toByteArray(Charsets.US_ASCII)

    fun of(vendor: String, title: String): ByteArray {
        val v = vendor.toByteArray(Charsets.UTF_8)
        val t = truncate(title)
        val size = MAGIC.size + 4 + v.size + 4 + 4 + TITLE.size + 4 + PAD.size + TEXT_BYTES
        val out = java.nio.ByteBuffer.allocate(size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put(MAGIC).putInt(v.size).put(v)
        out.putInt(2) // コメントの数
        out.putInt(TITLE.size + t.size).put(TITLE).put(t)
        out.putInt(PAD.size + TEXT_BYTES - t.size).put(PAD)
        while (out.hasRemaining()) out.put(' '.code.toByte())
        return out.array()
    }

    /** [packet] が OpusTags なら vendor 文字列、そうでなければ null。 */
    fun vendorOf(packet: ByteArray): String? {
        if (packet.size < MAGIC.size + 4 || !packet.copyOf(MAGIC.size).contentEquals(MAGIC)) return null
        val length = java.nio.ByteBuffer.wrap(packet, MAGIC.size, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        if (length < 0 || length > packet.size - MAGIC.size - 4) return null
        return String(packet, MAGIC.size + 4, length, Charsets.UTF_8)
    }

    /** UTF-8 で [TEXT_BYTES] バイトに収まるよう、文字の境目で切る。 */
    private fun truncate(title: String): ByteArray {
        var bytes = 0
        var end = 0
        while (end < title.length) {
            val cp = title.codePointAt(end)
            val n = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (bytes + n > TEXT_BYTES) break
            bytes += n
            end += Character.charCount(cp)
        }
        return title.substring(0, end).toByteArray(Charsets.UTF_8)
    }
}
