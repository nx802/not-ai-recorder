package io.github.nx802.zenchordrecorder.core.recording

import io.github.nx802.zenchordrecorder.core.container.OggOpusWriter
import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.diag.Diagnostics
import io.github.nx802.zenchordrecorder.core.diag.PacketStats
import io.github.nx802.zenchordrecorder.core.protocol.Battery
import io.github.nx802.zenchordrecorder.core.protocol.Commands
import io.github.nx802.zenchordrecorder.core.protocol.DeviceMessage
import io.github.nx802.zenchordrecorder.core.protocol.Notifications
import java.io.IOException

/**
 * 録音の状態機械（docs/design.md「録音の状態遷移」）。
 *
 * 1本のキューの上だけで呼ぶ（ロックを持たない）。操作・[LinkEvent]・[tick] を受け、コマンドを送り、ファイルへ書く。
 * ファイルを開いた後の経路は、保存済み・中断・失敗のどれでも必ずファイルを閉じる。
 */
class Recorder(
    private val link: ZenchordLink,
    private val store: RecordingStore,
    private val clock: Clock,
    private val diagnostics: Diagnostics = Diagnostics.NONE,
    private val serials: () -> Int = { kotlin.random.Random.nextInt() },
    /** 接続のたびに sdkkey で送る [Commands.SDK_KEY_BYTES] バイトを作る。 */
    private val sdkKeys: () -> ByteArray = { kotlin.random.Random.nextBytes(Commands.SDK_KEY_BYTES) },
) {
    var state: RecorderState = RecorderState.Idle
        private set
    var onStateChanged: (RecorderState) -> Unit = {}

    /** 左右の電池残量。接続していないとき・まだ届いていないときは null（docs/design.md「電池の問い合わせ」）。 */
    var battery: Battery? = null
        private set
    var onBatteryChanged: (Battery?) -> Unit = {}

    private var commandSentAt = 0L
    private var recordingStartedAt = 0L
    private var writer: OggOpusWriter? = null
    private var fileName = ""
    private var packets = 0

    /** 接続済み（Ready）になった時刻。接続が無ければ null。 */
    private var readyAt: Long? = null
    private val stats = PacketStats()

    fun connect() {
        if (!state.canConnect) return
        readyAt = null
        moveTo(RecorderState.Searching)
        link.connect()
    }

    /** 切断する（サービスが止まるとき・アプリが閉じられたとき）。録音中なら書けた分を閉じて保存済みにする。 */
    fun disconnect() {
        when (state) {
            is RecorderState.Recording, is RecorderState.Stopping -> finish(RecorderState.Saved(fileName, packets, connected = false))
            else -> if (state.canConnect) return else moveTo(RecorderState.Idle)
        }
        readyAt = null
        updateBattery(null)
        link.disconnect()
    }

    fun startRecording() {
        if (!state.connected) return
        commandSentAt = clock.nowMillis()
        moveTo(RecorderState.Starting)
        link.write(Commands.START_RECORDING)
    }

    fun stopRecording() {
        if (state !is RecorderState.Recording) return
        commandSentAt = clock.nowMillis()
        moveTo(RecorderState.Stopping(fileName, packets, elapsed()))
        link.write(Commands.STOP_RECORDING)
    }

    /**
     * アプリが閉じられた（アプリ一覧から消された）。録音に関わる状態（開始待ち・録音中・停止待ち）なら録音を続け、
     * それ以外なら切断して待機にする（docs/design.md「アプリが閉じられたとき」）。
     */
    fun appClosed() {
        when (state) {
            RecorderState.Starting, is RecorderState.Recording, is RecorderState.Stopping -> Unit
            else -> disconnect()
        }
    }

    /** 画面が開かれた。接続したままなら電池を問い合わせ直す。 */
    fun screenOpened() {
        if (readyAt != null) link.write(Commands.QUERY_BATTERY)
    }

    /** 応答の待ち時間と経過時間を進める。サービスが定期的に呼ぶ。 */
    fun tick() {
        val waited = clock.nowMillis() - commandSentAt
        when (state) {
            RecorderState.Starting -> if (waited >= RESPONSE_TIMEOUT_MILLIS) {
                moveTo(RecorderState.Failed(Failure.NO_RESPONSE, fileName = null, connected = true))
            }
            is RecorderState.Recording -> {
                moveTo(RecorderState.Recording(fileName, packets, elapsed()))
                reportStats()
            }
            is RecorderState.Stopping -> if (waited >= RESPONSE_TIMEOUT_MILLIS) {
                finish(RecorderState.Saved(fileName, packets, connected = true))
            } else {
                moveTo(RecorderState.Stopping(fileName, packets, elapsed()))
            }
            else -> Unit
        }
    }

    fun onLinkEvent(event: LinkEvent) {
        when (event) {
            LinkEvent.DeviceFound -> if (state == RecorderState.Searching) moveTo(RecorderState.Connecting)
            is LinkEvent.Ready -> onReady(event.mtu)
            is LinkEvent.Notification -> onNotification(event.bytes)
            LinkEvent.Disconnected -> onDisconnected()
            is LinkEvent.Failed -> onLinkFailed(event.reason)
        }
    }

    private fun onReady(mtu: Int) {
        if (state != RecorderState.Searching && state != RecorderState.Connecting) return
        if (mtu < MIN_MTU) {
            moveTo(RecorderState.Failed(Failure.MTU_TOO_SMALL, fileName = null, connected = false))
            link.disconnect()
        } else {
            readyAt = clock.nowMillis()
            moveTo(RecorderState.Connected)
            sendHandshake()
            // 電池は定期的には問い合わせない。接続直後と画面を開き直したときだけ（docs/design.md「電池の問い合わせ」）
            link.write(Commands.QUERY_BATTERY)
        }
    }

    /** 接続済みになった直後に一度だけ送る（docs/design.md「接続直後のハンドシェイク」）。応答は待たない。 */
    private fun sendHandshake() {
        link.write(Commands.QUERY_AUTHSN)
        link.write(Commands.sdkKey(sdkKeys()))
    }

    private fun onDisconnected() {
        readyAt?.let { diagnostics.record(DiagEvent.LinkLost(sinceReadyMillis = clock.nowMillis() - it)) }
        readyAt = null
        updateBattery(null)
        when (state) {
            RecorderState.Searching, RecorderState.Connecting ->
                moveTo(RecorderState.Failed(Failure.CONNECT_FAILED, fileName = null, connected = false))
            is RecorderState.Recording -> finish(RecorderState.Interrupted(fileName, packets))
            is RecorderState.Stopping -> finish(RecorderState.Saved(fileName, packets, connected = false))
            RecorderState.Connected, RecorderState.Starting -> moveTo(RecorderState.Disconnected)
            is RecorderState.Saved, is RecorderState.Failed -> if (state.connected) moveTo(RecorderState.Disconnected)
            RecorderState.Idle, RecorderState.Disconnected, is RecorderState.Interrupted -> Unit
        }
    }

    private fun onLinkFailed(reason: Failure) {
        when (state) {
            RecorderState.Searching, RecorderState.Connecting ->
                moveTo(RecorderState.Failed(reason, fileName = null, connected = false))
            else -> onDisconnected()
        }
    }

    private fun onNotification(bytes: ByteArray) {
        when (val message = Notifications.parse(bytes)) {
            is DeviceMessage.Audio -> onAudio(message.packet)
            is DeviceMessage.RecordAck -> onRecordAck(message.recording)
            is DeviceMessage.BatteryLevel -> {
                diagnostics.record(DiagEvent.NotificationReceived("battery"))
                updateBattery(message.battery)
            }
            is DeviceMessage.Other -> diagnostics.record(DiagEvent.NotificationReceived(message.name))
            DeviceMessage.Unrecognized -> diagnostics.record(DiagEvent.NotificationReceived(null))
        }
    }

    private fun onRecordAck(recording: Boolean) {
        when {
            recording && state == RecorderState.Starting -> beginFile()
            !recording && state is RecorderState.Stopping -> finish(RecorderState.Saved(fileName, packets, connected = true))
        }
    }

    private fun onAudio(packet: ByteArray) {
        if (state == RecorderState.Starting) {
            diagnostics.record(DiagEvent.AudioBeforeAck)
            if (!beginFile()) return
        }
        val w = writer ?: return
        val receivedAt = clock.nowMillis()
        try {
            w.write(packet)
        } catch (e: IOException) {
            onWriteFailed(e)
            return
        }
        packets++
        stats.onPacket(receivedAt, packet, writeMillis = clock.nowMillis() - receivedAt)
        reportStats()
        val s = state
        if (s is RecorderState.Recording) moveTo(RecorderState.Recording(fileName, packets, elapsed()))
        if (s is RecorderState.Stopping) moveTo(RecorderState.Stopping(fileName, packets, elapsed()))
    }

    /** 録音のファイルを作って録音中へ進む。作れなければ失敗にして停止を送る。 */
    private fun beginFile(): Boolean {
        val opened = try {
            store.create().also { writer = OggOpusWriter(it.sink, serials(), title = RecordingNames.titleOf(it.fileName)) }
        } catch (e: IOException) {
            diagnostics.record(DiagEvent.WriteFailed(e.javaClass.simpleName, e.message))
            moveTo(RecorderState.Failed(Failure.CANNOT_SAVE, fileName = null, connected = true))
            link.write(Commands.STOP_RECORDING)
            return false
        }
        fileName = opened.fileName
        packets = 0
        recordingStartedAt = clock.nowMillis()
        stats.start(recordingStartedAt)
        moveTo(RecorderState.Recording(fileName, packets, elapsedMillis = 0))
        return true
    }

    private fun onWriteFailed(e: IOException) {
        diagnostics.record(DiagEvent.WriteFailed(e.javaClass.simpleName, e.message))
        val wasRecording = state is RecorderState.Recording
        closeWriter()
        moveTo(RecorderState.Failed(Failure.CANNOT_SAVE, fileName, connected = true))
        if (wasRecording) link.write(Commands.STOP_RECORDING)
    }

    /** ファイルを閉じて [next] の状態へ進む。閉じられなければ失敗にする。 */
    private fun finish(next: RecorderState) {
        moveTo(if (closeWriter()) next else RecorderState.Failed(Failure.CANNOT_SAVE, fileName, next.connected))
    }

    private fun closeWriter(): Boolean {
        val w = writer ?: return true
        writer = null
        return try {
            w.close()
            true
        } catch (e: IOException) {
            diagnostics.record(DiagEvent.WriteFailed(e.javaClass.simpleName, e.message))
            false
        }
    }

    private fun updateBattery(next: Battery?) {
        if (next == battery) return
        battery = next
        onBatteryChanged(next)
    }

    private fun reportStats() {
        stats.takeSecond(clock.nowMillis())?.let(diagnostics::record)
    }

    private fun elapsed() = clock.nowMillis() - recordingStartedAt

    private fun moveTo(next: RecorderState) {
        val previous = state
        state = next
        if (previous::class != next::class) diagnostics.record(DiagEvent.StateChanged(name(previous), name(next)))
        onStateChanged(next)
    }

    private fun name(s: RecorderState) = when (s) {
        is RecorderState.Failed -> "Failed(${s.reason})"
        else -> s::class.simpleName ?: "?"
    }

    companion object {
        const val RESPONSE_TIMEOUT_MILLIS = 3_000L

        /** 音声の通知 98 バイト + ATT のヘッダー 3 バイト（docs/protocol.md「ATT MTU」）。 */
        const val MIN_MTU = 101
    }
}
