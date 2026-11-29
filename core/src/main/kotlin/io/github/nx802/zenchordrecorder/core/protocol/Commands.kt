package io.github.nx802.zenchordrecorder.core.protocol

/** アプリから送るコマンド（docs/protocol.md「コマンド」）。末尾の # を含めて1件の書き込みにする。 */
object Commands {
    val START_RECORDING: ByteArray get() = ascii("*APP#record#1#1#1#")
    val STOP_RECORDING: ByteArray get() = ascii("*APP#record#0#1#1#")
    val QUERY_BATTERY: ByteArray get() = ascii("*APP#battery#")
    val QUERY_AUTHSN: ByteArray get() = ascii("*APP#authsn#")

    /** `sdkkey` で渡すバイト数（docs/protocol.md「接続の維持」）。 */
    const val SDK_KEY_BYTES = 16

    /** `*APP#sdkkey#` + [payload] + `#`。[payload] はバイナリのまま挟む（`#` を含みうる）。 */
    fun sdkKey(payload: ByteArray): ByteArray = ascii("*APP#sdkkey#") + payload + ascii("#")

    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)
}
