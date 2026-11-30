package io.github.nx802.zenchordrecorder.core.recording

import io.github.nx802.zenchordrecorder.core.container.RecordingSink
import java.io.IOException

/** BLE の境界。app/ble が実装し、テストは偽物を使う。出来事は [LinkEvent] として [Recorder.onLinkEvent] へ順に届ける。 */
interface ZenchordLink {
    /** 機器を探して接続する。 */
    fun connect()

    /** コマンドを書く（Write Without Response）。 */
    fun write(command: ByteArray)

    fun disconnect()
}

sealed interface LinkEvent {
    /** 探していた機器が見つかり、GATT の接続を始めた。 */
    data object DeviceFound : LinkEvent

    /** 通知の購読まで終えた。[mtu] は確定した ATT MTU。 */
    data class Ready(val mtu: Int) : LinkEvent

    class Notification(val bytes: ByteArray) : LinkEvent

    data object Disconnected : LinkEvent

    data class Failed(val reason: Failure) : LinkEvent
}

/** 録音の書き込み先を作る。app/storage が MediaStore で実装する。 */
interface RecordingStore {
    @Throws(IOException::class)
    fun create(): OpenedRecording
}

class OpenedRecording(val fileName: String, val sink: RecordingSink)

/** 保存先にある録音。このアプリが作ったものだけが見える。app/storage が MediaStore で実装する。 */
interface SavedRecordings {
    fun exists(fileName: String): Boolean

    /** [fileName] の録音を [newName] に改名し、実際に付いた名前を返す。 */
    @Throws(IOException::class)
    fun rename(fileName: String, newName: String): String
}

/** 応答待ち・経過時間・診断の時刻。単調に進む時計。テストは手で進める。 */
fun interface Clock {
    fun nowMillis(): Long
}
