package io.github.nx802.zenchordrecorder.core.protocol

/** アプリから送るコマンド（docs/protocol.md「コマンド」）。末尾の # を含めて1件の書き込みにする。 */
object Commands {
    val START_RECORDING: ByteArray get() = ascii("*APP#record#1#1#1#")
    val STOP_RECORDING: ByteArray get() = ascii("*APP#record#0#1#1#")
    val QUERY_BATTERY: ByteArray get() = ascii("*APP#battery#")

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)
}
