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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
            AutoConnect.NOTHING -> Unit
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
        modifier = Modifier.safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(StatusText.title(context, state), style = MaterialTheme.typography.headlineSmall)
        StatusText.detail(context, state)?.let { Text(it) }
        if (notOnPhone) Text(stringResource(R.string.not_on_phone))
        if (permissionMissing) Text(stringResource(R.string.permission_needed))

        StatusText.fileName(state)?.let { Text(stringResource(R.string.label_file, it)) }
        progress(state)?.let { (elapsedMillis, packets) ->
            elapsedMillis?.let { Text(stringResource(R.string.label_elapsed, StatusText.elapsed(it))) }
            Text(stringResource(R.string.label_packets, packets))
        }
        Text(stringResource(R.string.label_location))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.canConnect) {
                Button(onClick = ::connect) { Text(stringResource(R.string.action_connect)) }
            } else {
                OutlinedButton(onClick = { RecorderService.send(context, RecorderService.ACTION_DISCONNECT) }) {
                    Text(stringResource(R.string.action_disconnect))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = state.connected,
                onClick = { RecorderService.send(context, RecorderService.ACTION_START) },
            ) { Text(stringResource(R.string.action_start)) }
            Button(
                enabled = state is RecorderState.Recording,
                onClick = { RecorderService.send(context, RecorderService.ACTION_STOP) },
            ) { Text(stringResource(R.string.action_stop)) }
        }
    }
}

/** 経過時間（録音中・停止待ちだけ）と受信したパケットの数。録音に関わらない状態では null。 */
private fun progress(state: RecorderState): Pair<Long?, Int>? = when (state) {
    is RecorderState.Recording -> state.elapsedMillis to state.packets
    is RecorderState.Stopping -> state.elapsedMillis to state.packets
    is RecorderState.Saved -> null to state.packets
    is RecorderState.Interrupted -> null to state.packets
    else -> null
}
