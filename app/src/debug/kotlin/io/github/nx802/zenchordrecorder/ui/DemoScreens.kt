package io.github.nx802.zenchordrecorder.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import io.github.nx802.zenchordrecorder.core.protocol.Battery
import io.github.nx802.zenchordrecorder.core.recording.Failure
import io.github.nx802.zenchordrecorder.core.recording.RecorderState
import io.github.nx802.zenchordrecorder.core.recording.RecordingNames

/** 見本1つ分の表示。[naming] があれば、そのファイル名のダイアログを出した状態にする。 */
data class Demo(
    val state: RecorderState,
    val battery: Battery? = null,
    val notOnPhone: Boolean = false,
    val permissionMissing: Boolean = false,
    val naming: String? = null,
)

/**
 * debug は、画面を開く intent の追加情報 `demo` で名前を指定した見本の状態を表示する（docs/design.md「見本の画面」）。
 * 見本の表示では BLE・録音・自動接続・権限の要求をせず、ボタンを押しても何も起きない。
 */
object DemoScreens {
    private const val EXTRA_DEMO = "demo"
    private const val FILE = "20261130-105411" + RecordingNames.EXTENSION
    private val FULL = Battery(80, 80)

    /** 名前 → 見本。並びは撮影のスクリプトが撮る順と同じにする。 */
    val samples: Map<String, Demo> = linkedMapOf(
        "idle" to Demo(RecorderState.Idle),
        "idle_not_on_phone" to Demo(RecorderState.Idle, notOnPhone = true),
        "idle_permission" to Demo(RecorderState.Idle, permissionMissing = true),
        "connecting" to Demo(RecorderState.Connecting),
        "ready" to Demo(RecorderState.Connected, FULL),
        "ready_low" to Demo(RecorderState.Connected, Battery(25, null)),
        "starting" to Demo(RecorderState.Starting, FULL),
        "recording" to Demo(RecorderState.Recording(FILE, packets = 7900, elapsedMillis = 158_000), FULL),
        "stopping" to Demo(RecorderState.Stopping(FILE, packets = 7900, elapsedMillis = 158_000), FULL),
        "saved" to Demo(RecorderState.Saved(FILE, packets = 7900, connected = true), FULL),
        "rename" to Demo(RecorderState.Saved(FILE, packets = 7900, connected = true), FULL, naming = FILE),
        "disconnected" to Demo(RecorderState.Disconnected),
        "interrupted" to Demo(RecorderState.Interrupted(FILE, packets = 120)),
        "failed_not_found" to Demo(RecorderState.Failed(Failure.DEVICE_NOT_FOUND, fileName = null, connected = false)),
        "failed_cannot_save" to Demo(RecorderState.Failed(Failure.CANNOT_SAVE, fileName = FILE, connected = true), FULL),
        "failed_bluetooth_off" to Demo(RecorderState.Failed(Failure.BLUETOOTH_OFF, fileName = null, connected = false)),
    )

    /** [name] の見本。一覧に無い名前（`off` を含む）と指定なしでは null で、ふだんの表示にする。 */
    fun find(name: String?): Demo? = samples[name]

    /** [intent] が見本を指定していれば、その見本を描く画面。指定が無ければ null。 */
    fun content(intent: Intent?): (@Composable () -> Unit)? {
        val demo = find(intent?.getStringExtra(EXTRA_DEMO)) ?: return null
        return { DemoScreen(demo) }
    }
}

@Composable
private fun DemoScreen(demo: Demo) {
    RecorderContent(
        state = demo.state,
        battery = demo.battery,
        notOnPhone = demo.notOnPhone,
        permissionMissing = demo.permissionMissing,
        onStart = {},
        onStop = {},
        onOpenFolder = {},
    )
    demo.naming?.let { NameDialog(initial = it.removeSuffix(RecordingNames.EXTENSION), onSave = {}, onCancel = {}) }
}
