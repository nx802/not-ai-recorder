package io.github.nx802.zenchordrecorder.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import io.github.nx802.zenchordrecorder.R
import io.github.nx802.zenchordrecorder.ble.GattZenchordLink
import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import io.github.nx802.zenchordrecorder.core.protocol.Battery
import io.github.nx802.zenchordrecorder.core.protocol.Commands
import io.github.nx802.zenchordrecorder.core.recording.Failure
import io.github.nx802.zenchordrecorder.core.recording.Recorder
import io.github.nx802.zenchordrecorder.core.recording.RecorderState
import io.github.nx802.zenchordrecorder.diag.AppDiagnostics
import io.github.nx802.zenchordrecorder.diag.DiagnosticsFactory
import io.github.nx802.zenchordrecorder.storage.MediaStoreRecordingStore
import io.github.nx802.zenchordrecorder.ui.Aux
import io.github.nx802.zenchordrecorder.ui.StatusText
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 録音の状態機械を持つフォアグラウンドサービス（種類 connectedDevice。docs/design.md「フォアグラウンドサービス」）。
 *
 * 接続しているあいだ動き続け、画面を閉じても録音を続ける。状態機械・BLE・書き込みは1本のスレッド（[handler]）の上だけで動かす。
 * 画面と通知の操作は Intent の action で受け、同じ経路で状態機械へ渡す。
 */
class RecorderService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var recorder: Recorder
    private lateinit var diagnostics: AppDiagnostics
    private lateinit var notifications: NotificationManager
    private val secureRandom = SecureRandom()
    private var shownText: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(NotificationManager::class.java)
        createChannels()
        thread = HandlerThread("recorder").also { it.start() }
        handler = Handler(thread.looper)
        diagnostics = DiagnosticsFactory.create(this)
        recorder = Recorder(
            link = GattZenchordLink(this, handler, { recorder.onLinkEvent(it) }, diagnostics),
            store = MediaStoreRecordingStore(applicationContext),
            clock = { SystemClock.elapsedRealtime() },
            diagnostics = diagnostics,
            sdkKeys = { ByteArray(Commands.SDK_KEY_BYTES).also(secureRandom::nextBytes) },
        )
        recorder.onStateChanged = ::onState
        recorder.onBatteryChanged = { mutableBattery.value = it }
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService で始めたら、すぐに前面へ出す
        if (!enterForeground()) return START_NOT_STICKY
        val action = intent?.action
        handler.post {
            when (action) {
                ACTION_CONNECT -> recorder.connect()
                ACTION_START -> recorder.startRecording()
                ACTION_STOP -> recorder.stopRecording()
                ACTION_SCREEN_OPENED -> recorder.screenOpened()
            }
            leaveIfDone(recorder.state)
        }
        return START_NOT_STICKY
    }

    /** アプリ一覧から閉じられた。録音中でなければ状態機械が切断して待機にし、[onState] でサービスが止まる。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        handler.post { recorder.appClosed() }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        handler.post {
            recorder.disconnect() // 録音中なら書けた分を閉じる
            diagnostics.close()
        }
        thread.quitSafely()
        super.onDestroy()
    }

    private fun enterForeground(): Boolean = try {
        startForeground(ONGOING_ID, ongoing(mutableState.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        true
    } catch (e: SecurityException) {
        // connectedDevice の前提（BLUETOOTH_CONNECT の許可）が無い
        diagnostics.record(DiagEvent.Link("前面に出せない ${e.javaClass.simpleName}"))
        mutableState.value = RecorderState.Failed(Failure.PERMISSION_DENIED, fileName = null, connected = false)
        stopSelf()
        false
    }

    private val ticker = object : Runnable {
        override fun run() {
            recorder.tick()
            handler.postDelayed(this, TICK_MILLIS)
        }
    }

    private fun onState(state: RecorderState) {
        mutableState.value = state
        val text = notificationText(state)
        if (text != shownText) {
            shownText = text
            notifications.notify(ONGOING_ID, ongoing(state))
        }
        if (state is RecorderState.Interrupted || state is RecorderState.Failed) alert(state)
        leaveIfDone(state)
    }

    /** 接続が無くなったら前面から降りて止まる。 */
    private fun leaveIfDone(state: RecorderState) {
        if (!state.canConnect) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notificationText(state: RecorderState): String {
        val title = getString(StatusText.title(state))
        return when (state) {
            is RecorderState.Recording -> "$title ${StatusText.elapsed(state.elapsedMillis)}"
            is RecorderState.Stopping -> "$title ${StatusText.elapsed(state.elapsedMillis)}"
            else -> title
        }
    }

    private fun ongoing(state: RecorderState): Notification {
        val builder = Notification.Builder(this, CHANNEL_RECORDING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(notificationText(state))
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (state is RecorderState.Recording) {
            builder.addAction(Notification.Action.Builder(null, getString(R.string.action_stop), command(ACTION_STOP)).build())
        }
        return builder.build()
    }

    private fun alert(state: RecorderState) {
        // 受信数は通知に出さない
        val lines = StatusText.aux(state).filterIsInstance<Aux.Text>().map { StatusText.text(this, it) }
        val text = (listOf(getString(StatusText.title(state))) + lines).joinToString("\n")
        val notification = Notification.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        notifications.notify(ALERT_ID, notification)
    }

    private fun openApp(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun command(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(), Intent(this, RecorderService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createChannels() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORDING, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    companion object {
        const val ACTION_CONNECT = "io.github.nx802.zenchordrecorder.CONNECT"
        const val ACTION_START = "io.github.nx802.zenchordrecorder.START"
        const val ACTION_STOP = "io.github.nx802.zenchordrecorder.STOP"

        /** 接続したまま画面が前に戻った。電池を問い合わせ直す（docs/design.md「電池の問い合わせ」）。 */
        const val ACTION_SCREEN_OPENED = "io.github.nx802.zenchordrecorder.SCREEN_OPENED"

        private const val CHANNEL_RECORDING = "recording"
        private const val CHANNEL_ALERTS = "alerts"
        private const val ONGOING_ID = 1
        private const val ALERT_ID = 2
        private const val TICK_MILLIS = 250L

        private val mutableState = MutableStateFlow<RecorderState>(RecorderState.Idle)

        /** 画面が表示する状態。サービスが止まっていても最後の状態（中断など）を持つ。 */
        val state: StateFlow<RecorderState> = mutableState.asStateFlow()

        private val mutableBattery = MutableStateFlow<Battery?>(null)

        /** 左右の電池残量。接続していないときは null。 */
        val battery: StateFlow<Battery?> = mutableBattery.asStateFlow()

        /** 画面の操作。画面が見えている状態から呼ぶ（バックグラウンドからはフォアグラウンドサービスを始められない）。 */
        fun send(context: Context, action: String) {
            context.startForegroundService(Intent(context, RecorderService::class.java).setAction(action))
        }
    }
}
