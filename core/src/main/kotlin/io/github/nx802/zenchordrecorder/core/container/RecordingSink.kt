package io.github.nx802.zenchordrecorder.core.container

import java.io.IOException

/** 録音の書き込み先。app は MediaStore で実装し、テストはメモリで実装する。 */
interface RecordingSink {
    @Throws(IOException::class)
    fun write(bytes: ByteArray)

    /** 記憶装置まで書き出す（FileDescriptor.sync 相当）。 */
    @Throws(IOException::class)
    fun sync()

    @Throws(IOException::class)
    fun close()
}
