package io.github.nx802.zenchordrecorder.core.testing

import io.github.nx802.zenchordrecorder.core.container.RecordingSink
import java.io.ByteArrayOutputStream
import java.io.IOException

/** メモリの書き込み先。同期した時点の長さを覚え、指定した回数の書き込みの後で失敗させられる。 */
class MemorySink(private val failAfterWrites: Int = Int.MAX_VALUE) : RecordingSink {
    private val buffer = ByteArrayOutputStream()
    private var writes = 0

    var syncedLength = 0
        private set
    var closed = false
        private set

    val bytes: ByteArray get() = buffer.toByteArray()
    val syncedBytes: ByteArray get() = bytes.copyOf(syncedLength)

    override fun write(bytes: ByteArray) {
        check(!closed) { "閉じた後に書かれた" }
        if (writes >= failAfterWrites) throw IOException("No space left on device")
        writes++
        buffer.write(bytes)
    }

    override fun sync() {
        syncedLength = buffer.size()
    }

    override fun close() {
        closed = true
    }
}
