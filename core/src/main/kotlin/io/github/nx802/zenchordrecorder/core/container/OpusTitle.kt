package io.github.nx802.zenchordrecorder.core.container

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 保存した録音の曲名（OpusTags の TITLE）を書き直す（docs/design.md「保存形式」「ファイル名」）。
 *
 * ファイルの先頭の OpusTags のページだけを、同じバイト長で作り直す。音声のページには触れないので、
 * 書き直しの途中で止まっても失うのはこのページだけで、ページを読み飛ばせる再生ソフトなら音声は残る。
 */
object OpusTitle {
    /** ファイルの先頭からこの長さを読めば、OpusHead と OpusTags のページの終わりまで入る。 */
    const val HEAD_BYTES = 4096

    /** ファイルの [offset] バイト目から [bytes] を上書きする。 */
    class Patch(val offset: Int, val bytes: ByteArray)

    /**
     * [head] はファイルの先頭（短いファイルなら全体）。OpusTags のページを曲名 [title] で作り直したものを返す。
     * 長すぎる曲名は UTF-8 の文字の境目で切る。固定の大きさの OpusTags でなければ（空きの無い古い形など）書き直せない。
     */
    @Throws(IOException::class)
    fun rewrite(head: ByteArray, title: String): Patch {
        val first = page(head, 0)
        val tags = page(head, first.end)
        val body = head.copyOfRange(tags.bodyStart, tags.end)
        if (!tags.singlePacket) throw IOException("OpusTags のページに別のパケットがあります")
        val vendor = OpusTags.vendorOf(body) ?: throw IOException("2 ページ目が OpusTags ではありません")
        val newBody = OpusTags.of(vendor, title)
        if (newBody.size != body.size) throw IOException("OpusTags に曲名を書き直す空きがありません")
        val out = head.copyOfRange(tags.start, tags.end)
        newBody.copyInto(out, tags.bodyStart - tags.start)
        for (i in CRC_AT until CRC_AT + 4) out[i] = 0
        ByteBuffer.wrap(out, CRC_AT, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(OggCrc.of(out))
        return Patch(tags.start, out)
    }

    private class Page(val start: Int, val bodyStart: Int, val end: Int, val singlePacket: Boolean)

    private fun page(bytes: ByteArray, at: Int): Page {
        if (at + HEADER_SIZE > bytes.size || String(bytes, at, 4, Charsets.US_ASCII) != "OggS") {
            throw IOException("Ogg のページが読めません")
        }
        val segments = bytes[at + 26].toInt() and 0xFF
        val bodyStart = at + HEADER_SIZE + segments
        if (bodyStart > bytes.size) throw IOException("Ogg のページが途中で切れています")
        val lacing = (0 until segments).map { bytes[at + HEADER_SIZE + it].toInt() and 0xFF }
        val end = bodyStart + lacing.sum()
        if (end > bytes.size) throw IOException("Ogg のページが途中で切れています")
        // 1 パケットだけで、このページで終わる: 最後の値だけが 255 未満
        val single = lacing.isNotEmpty() && lacing.dropLast(1).all { it == 255 } && lacing.last() < 255
        return Page(at, bodyStart, end, single)
    }

    private const val HEADER_SIZE = 27
    private const val CRC_AT = 22
}
