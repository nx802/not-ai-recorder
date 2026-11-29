package io.github.nx802.zenchordrecorder.core.diag

/** 診断ログの書き出し先（docs/design.md「診断ログ」）。debug は書き、release は何もしない。 */
fun interface Diagnostics {
    fun record(event: DiagEvent)

    companion object {
        val NONE = Diagnostics { }
    }
}

/** 診断ログに書く出来事。音声・通知の中身・機器の識別値は持たない。 */
sealed interface DiagEvent {
    data class StateChanged(val from: String, val to: String) : DiagEvent

    /** 録音に使わない通知の名前。名前の形をしていない通知は [name] が null。 */
    data class NotificationReceived(val name: String?) : DiagEvent

    /** 開始の応答より先に音声の通知が届いた。 */
    data object AudioBeforeAck : DiagEvent

    /**
     * 録音中の 1 秒ごとの集計。[maxIntervalMillis] は音声の通知の受信間隔の最大値、
     * [unexpectedLength]・[unexpectedToc] は長さ・先頭バイトが観測（docs/protocol.md）と違ったパケットの数、
     * [maxWriteMillis] は 1 パケットの書き込み（同期を含む）にかかった時間の最大値。
     */
    data class PacketsPerSecond(
        val packets: Int,
        val maxIntervalMillis: Long,
        val intervalsOver200Millis: Int,
        val unexpectedLength: Int,
        val unexpectedToc: Int,
        val maxWriteMillis: Long,
    ) : DiagEvent

    /** 書き込みの失敗。[message] は例外のメッセージ。 */
    data class WriteFailed(val type: String, val message: String?) : DiagEvent

    /** 接続済み（Ready）の後にイヤホン側から接続が切れた。[sinceReadyMillis] は接続済みになってからの経過時間。 */
    data class LinkLost(val sinceReadyMillis: Long) : DiagEvent

    /** app/ble の出来事（接続状態・GATT のステータスコードなど）。機器の識別値を入れない。 */
    data class Link(val message: String) : DiagEvent
}
