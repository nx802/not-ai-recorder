package io.github.nx802.zenchordrecorder.core.recording

/** 失敗の理由。画面の文言は app が決める。 */
enum class Failure {
    /** イヤホンが開始の応答を返さない */
    NO_RESPONSE,

    /** ファイルを作れない・書けない */
    CANNOT_SAVE,
    BLUETOOTH_OFF,
    PERMISSION_DENIED,
    DEVICE_NOT_FOUND,
    MULTIPLE_DEVICES,
    CONNECT_FAILED,

    /** 主サービスか Characteristic が無い */
    SERVICE_MISSING,

    /** 通知の購読ができない */
    SUBSCRIBE_FAILED,

    /** 確定した MTU が音声の通知に足りない */
    MTU_TOO_SMALL,
}

/** 録音の状態（docs/design.md「録音の状態遷移」）。保存済み・中断・失敗は、次の操作では接続済みか待機として扱う。 */
sealed interface RecorderState {
    /** 接続していて、録音していない。この状態から録音を始められる。 */
    val connected: Boolean

    /** 接続していない。この状態から接続を始められる。 */
    val canConnect: Boolean get() = false

    data object Idle : RecorderState {
        override val connected get() = false
        override val canConnect get() = true
    }

    data object Searching : RecorderState {
        override val connected get() = false
    }

    data object Connecting : RecorderState {
        override val connected get() = false
    }

    data object Connected : RecorderState {
        override val connected get() = true
    }

    /** 録音していないときに接続が切れた。 */
    data object Disconnected : RecorderState {
        override val connected get() = false
        override val canConnect get() = true
    }

    data object Starting : RecorderState {
        override val connected get() = false
    }

    data class Recording(val fileName: String, val packets: Int, val elapsedMillis: Long) : RecorderState {
        override val connected get() = false
    }

    data class Stopping(val fileName: String, val packets: Int, val elapsedMillis: Long) : RecorderState {
        override val connected get() = false
    }

    data class Saved(val fileName: String, val packets: Int, override val connected: Boolean) : RecorderState {
        override val canConnect get() = !connected
    }

    /** 録音中に接続が切れた。それまでの分はファイルに残っている。 */
    data class Interrupted(val fileName: String, val packets: Int) : RecorderState {
        override val connected get() = false
        override val canConnect get() = true
    }

    /** [fileName] は書きかけのファイルがあったときだけ入る。 */
    data class Failed(val reason: Failure, val fileName: String?, override val connected: Boolean) : RecorderState {
        override val canConnect get() = !connected
    }
}
