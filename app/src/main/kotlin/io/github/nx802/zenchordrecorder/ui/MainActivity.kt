package io.github.nx802.zenchordrecorder.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nx802.zenchordrecorder.R
import io.github.nx802.zenchordrecorder.ble.PhoneAudioDevices
import io.github.nx802.zenchordrecorder.core.recording.AutoConnect
import io.github.nx802.zenchordrecorder.core.recording.RecorderState
import io.github.nx802.zenchordrecorder.service.RecorderService

/**
 * 1画面（docs/design.md「最初の実機確認の構成」）。サービスの状態を表示し、操作をサービスへ渡すだけにする。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // 画面は常に暗い配色で表示する（端末の明暗設定に従わない）。システムバーも暗い地に明るいアイコンにする
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    RecorderScreen()
                }
            }
        }
    }
}

/** 接続に要る権限。通知の許可は無くても録音できるので、求めるが必須にしない（docs/requirements.md R6）。 */
private val requiredPermissions = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
private val requestedPermissions =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) requiredPermissions + Manifest.permission.POST_NOTIFICATIONS else requiredPermissions

/** 権限を求めたあとに何をするか。自動接続なら通話・音声の接続を確かめるところから、手動の接続なら接続から始める。 */
private enum class AfterGrant { CHECK_PHONE, CONNECT }

@Composable
private fun RecorderScreen() {
    val context = LocalContext.current
    val state by RecorderService.state.collectAsStateWithLifecycle()
    val battery by RecorderService.battery.collectAsStateWithLifecycle()
    var permissionMissing by remember { mutableStateOf(false) }
    var notOnPhone by remember { mutableStateOf(false) }
    // 権限の画面を出している間に画面が作り直されても、二重に求めず、許可のあとの続きを失わない
    var pendingRequest by rememberSaveable { mutableStateOf<AfterGrant?>(null) }

    fun startConnect() {
        permissionMissing = false
        notOnPhone = false
        RecorderService.send(context, RecorderService.ACTION_CONNECT)
    }

    /** 通話・音声の接続中の機器が [names] のときに、接続を始めるかを決める（docs/design.md「画面を開いたときの自動接続」）。 */
    fun autoConnect(names: List<String>) {
        when (AutoConnect.decide(names, RecorderService.state.value)) {
            AutoConnect.CONNECT -> startConnect()
            AutoConnect.NOT_ON_PHONE -> notOnPhone = true
            // 接続したまま画面を開き直した。残量を出し直すため電池を問い合わせる
            AutoConnect.NOTHING -> RecorderService.send(context, RecorderService.ACTION_SCREEN_OPENED)
        }
    }

    fun checkPhone() = PhoneAudioDevices.connectedNames(context, ::autoConnect)

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val next = pendingRequest
        pendingRequest = null
        val granted = requiredPermissions.all { result[it] == true || context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        permissionMissing = !granted
        if (granted) {
            when (next) {
                AfterGrant.CHECK_PHONE -> checkPhone()
                AfterGrant.CONNECT -> startConnect()
                null -> Unit
            }
        }
    }

    /** 権限がそろっていれば [action] をし、足りなければ求めて、許可されたら [after] の続きをする。 */
    fun withPermissions(after: AfterGrant, action: () -> Unit) {
        val missing = requestedPermissions.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            action()
        } else if (pendingRequest == null) {
            pendingRequest = after
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    fun connect() = withPermissions(AfterGrant.CONNECT, ::startConnect)

    // 画面が作られたときに一度だけ確かめる。裏から前に戻しただけでは確かめない（docs/requirements.md R1）
    LaunchedEffect(Unit) { withPermissions(AfterGrant.CHECK_PHONE, ::checkPhone) }

    // 画面が見えている間に通話・音声の接続へ Zenchord がつながったら、接続を始める。
    // 見えていないときはフォアグラウンドサービスを始められないので受けない
    LifecycleStartEffect(Unit) {
        // つながったのが別の機器なら何もしない（Zenchord が無いとは言えないので、表示も変えない）
        val receiver = PhoneAudioDevices.connectionReceiver { name ->
            if (AutoConnect.decide(listOf(name), RecorderService.state.value) == AutoConnect.CONNECT) startConnect()
        }
        PhoneAudioDevices.register(context, receiver)
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 上: 状態と詳細。右上に接続・切断
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(StatusText.title(context, state), style = MaterialTheme.typography.headlineMedium)
                battery?.let { Text(it.label) }
                StatusText.detail(context, state)?.let { Text(it) }
                if (notOnPhone) Text(stringResource(R.string.not_on_phone))
                if (permissionMissing) Text(stringResource(R.string.permission_needed))
            }
            ConnectionButton(
                canConnect = state.canConnect,
                onConnect = ::connect,
                onDisconnect = { RecorderService.send(context, RecorderService.ACTION_DISCONNECT) },
            )
        }

        // 中央: 経過時間を大きく。その下にファイル名と受信数
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            progress(state)?.let { (elapsedMillis, packets) ->
                elapsedMillis?.let {
                    val elapsed = StatusText.elapsed(it)
                    val label = stringResource(R.string.label_elapsed, elapsed)
                    Text(
                        elapsed,
                        modifier = Modifier.semantics { contentDescription = label },
                        style = MaterialTheme.typography.displayLarge,
                    )
                }
                StatusText.fileName(state)?.let { Text(stringResource(R.string.label_file, it), style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.label_packets, packets), style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.weight(1f))

        // 最下端: 保存先と録音ボタン
        Text(stringResource(R.string.label_location), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        RecordButton(
            recording = state is RecorderState.Recording,
            canStart = state.connected,
            onStart = { RecorderService.send(context, RecorderService.ACTION_START) },
            onStop = { RecorderService.send(context, RecorderService.ACTION_STOP) },
        )
    }
}

/** 接続していなければ接続、それ以外（探している・接続中・接続済み・録音中）は切断のアイコン。 */
@Composable
private fun ConnectionButton(canConnect: Boolean, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    IconButton(onClick = if (canConnect) onConnect else onDisconnect) {
        Icon(
            painter = painterResource(if (canConnect) R.drawable.ic_bluetooth else R.drawable.ic_bluetooth_disabled),
            contentDescription = stringResource(if (canConnect) R.string.action_connect else R.string.action_disconnect),
        )
    }
}

/** 録音の開始と停止を同じ位置で切り替える丸いボタン。止まっているときは赤い丸、録音中は四角。 */
@Composable
private fun RecordButton(recording: Boolean, canStart: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    val enabled = recording || canStart
    val description = stringResource(if (recording) R.string.action_stop else R.string.action_start)
    val ring = MaterialTheme.colorScheme.onSurface
    // 赤は配色ではなく録音の記号として使う
    val mark = if (recording) ring else RecordRed
    OutlinedIconButton(
        onClick = if (recording) onStop else onStart,
        enabled = enabled,
        modifier = Modifier.size(88.dp).semantics { contentDescription = description },
        shape = CircleShape,
        border = BorderStroke(4.dp, if (enabled) ring else ring.copy(alpha = DISABLED_ALPHA)),
    ) {
        Box(
            Modifier
                .size(if (recording) 32.dp else 60.dp)
                .background(
                    color = if (enabled) mark else mark.copy(alpha = DISABLED_ALPHA),
                    shape = if (recording) RoundedCornerShape(6.dp) else CircleShape,
                ),
        )
    }
}

private val RecordRed = ComposeColor(0xFFE53935)
private const val DISABLED_ALPHA = 0.38f

/** 経過時間（録音中・停止待ちだけ）と受信したパケットの数。録音に関わらない状態では null。 */
private fun progress(state: RecorderState): Pair<Long?, Int>? = when (state) {
    is RecorderState.Recording -> state.elapsedMillis to state.packets
    is RecorderState.Stopping -> state.elapsedMillis to state.packets
    is RecorderState.Saved -> null to state.packets
    is RecorderState.Interrupted -> null to state.packets
    else -> null
}
