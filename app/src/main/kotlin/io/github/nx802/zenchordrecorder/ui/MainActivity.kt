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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nx802.zenchordrecorder.R
import io.github.nx802.zenchordrecorder.ble.PhoneAudioDevices
import io.github.nx802.zenchordrecorder.core.protocol.Battery
import io.github.nx802.zenchordrecorder.core.protocol.BatteryTier
import io.github.nx802.zenchordrecorder.core.recording.AutoConnect
import io.github.nx802.zenchordrecorder.core.recording.RecorderState
import io.github.nx802.zenchordrecorder.service.RecorderService
import kotlin.math.roundToInt

/**
 * 1画面（docs/design.md「画面」）。サービスの状態を表示し、操作をサービスへ渡すだけにする。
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

@Composable
private fun RecorderScreen() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by RecorderService.state.collectAsStateWithLifecycle()
    val battery by RecorderService.battery.collectAsStateWithLifecycle()
    var permissionMissing by remember { mutableStateOf(false) }
    var notOnPhone by remember { mutableStateOf(false) }
    // 権限の画面を出している間に画面が作り直されても、二重に求めない
    var requesting by rememberSaveable { mutableStateOf(false) }

    fun startConnect() {
        permissionMissing = false
        notOnPhone = false
        RecorderService.send(context, RecorderService.ACTION_CONNECT)
    }

    /** 通話・音声の接続中の機器が [names] のときに、接続を始めるかを決める（docs/design.md「画面を開いたときの自動接続」）。 */
    fun autoConnect(names: List<String>) {
        // 名前の一覧は非同期に返る。返ったときに画面が裏にあれば、フォアグラウンドサービスを始められないので何もしない。
        // 次に画面が前に出たときに確かめ直す
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        when (AutoConnect.decide(names, RecorderService.state.value)) {
            AutoConnect.CONNECT -> startConnect()
            AutoConnect.NOT_ON_PHONE -> notOnPhone = true
            // 接続したまま画面が前に戻った。残量を出し直すため電池を問い合わせる
            AutoConnect.NOTHING -> RecorderService.send(context, RecorderService.ACTION_SCREEN_OPENED)
        }
    }

    fun checkPhone() = PhoneAudioDevices.connectedNames(context, ::autoConnect)

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        requesting = false
        val granted = requiredPermissions.all { result[it] == true || context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        permissionMissing = !granted
        if (granted) checkPhone()
    }

    /** 権限がそろっていれば通話・音声の接続を確かめ、足りなければ求めて、許可されたら確かめる。 */
    fun checkPhoneWithPermissions() {
        val missing = requestedPermissions.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            checkPhone()
        } else if (!requesting) {
            requesting = true
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    // 画面が前に出るたび（作られたとき・裏から前に戻したとき）に確かめる（docs/requirements.md R1）。
    // 前に出ている間に通話・音声の接続へ Zenchord がつながったら、接続を始める。
    // 見えていないときはフォアグラウンドサービスを始められないので受けない
    LifecycleStartEffect(Unit) {
        checkPhoneWithPermissions()
        // つながったのが別の機器なら何もしない（Zenchord が無いとは言えないので、表示も変えない）
        val receiver = PhoneAudioDevices.connectionReceiver { name ->
            if (AutoConnect.decide(listOf(name), RecorderService.state.value) == AutoConnect.CONNECT) startConnect()
        }
        PhoneAudioDevices.register(context, receiver)
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }

    val connection = StatusText.connection(state)
    // 各要素の位置は UI 画像から測った比で決める（docs/design.md「画面」）。
    // 経過時間は、ほかの要素の有無や行の数にかかわらず中央に固定し、録音状態と補助の文字はその下へ並べる
    Layout(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        content = {
            // 上: イヤホンのアイコン・接続状態・左右の電池。接続していないときは出さない
            Box(Modifier.layoutId(Slot.TOP).fillMaxWidth().padding(horizontal = 24.dp)) {
                connection?.let { ConnectionBar(it, battery.takeIf { _ -> it == Connection.CONNECTED }) }
            }

            val running = state is RecorderState.Recording || state is RecorderState.Stopping
            val elapsed = StatusText.elapsed(StatusText.elapsedMillis(state))
            val elapsedLabel = stringResource(R.string.label_elapsed, elapsed)
            Text(
                elapsed,
                modifier = Modifier.layoutId(Slot.ELAPSED).semantics { contentDescription = elapsedLabel },
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Light,
                color = if (running) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.layoutId(Slot.STATE).padding(horizontal = 24.dp)) {
                StateLine(StatusText.title(context, state), recording = state is RecorderState.Recording)
            }
            Column(
                modifier = Modifier.layoutId(Slot.AUX).padding(start = 24.dp, end = 24.dp, top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 補助の文字は録音状態の 3/4 の大きさにする
                val aux = stateStyle().let { it.copy(fontSize = it.fontSize * AUX_SCALE) }
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                StatusText.detail(context, state)?.let { Text(it, style = aux, color = muted, textAlign = TextAlign.Center) }
                StatusText.packets(state)?.let { Text(stringResource(R.string.label_packets, it), style = aux, color = muted) }
                if (notOnPhone) Text(stringResource(R.string.not_on_phone), style = aux, color = muted, textAlign = TextAlign.Center)
                if (permissionMissing) Text(stringResource(R.string.permission_needed), style = aux, color = muted, textAlign = TextAlign.Center)
            }

            // 最下段: 録音ボタンと保存先
            RecordButton(
                modifier = Modifier.layoutId(Slot.BUTTON),
                recording = state is RecorderState.Recording,
                canStart = state.connected,
                onStart = { RecorderService.send(context, RecorderService.ACTION_START) },
                onStop = { RecorderService.send(context, RecorderService.ACTION_STOP) },
            )
            Text(
                stringResource(R.string.label_location),
                modifier = Modifier.layoutId(Slot.LOCATION),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        fun measure(slot: Slot, c: Constraints = loose) = measurables.first { it.layoutId == slot }.measure(c)
        val diameter = (width * BUTTON_DIAMETER).roundToInt()
        val top = measure(Slot.TOP)
        val elapsed = measure(Slot.ELAPSED)
        val stateLine = measure(Slot.STATE)
        val aux = measure(Slot.AUX)
        val button = measure(Slot.BUTTON, Constraints.fixed(diameter, diameter))
        val location = measure(Slot.LOCATION)
        fun Placeable.x() = (width - this.width) / 2
        fun Placeable.centeredAt(ratio: Float) = (height * ratio - this.height / 2f).roundToInt()
        layout(width, height) {
            top.place(top.x(), top.centeredAt(TOP_Y))
            elapsed.place(elapsed.x(), elapsed.centeredAt(ELAPSED_Y))
            val stateY = stateLine.centeredAt(STATE_Y)
            stateLine.place(stateLine.x(), stateY)
            aux.place(aux.x(), stateY + stateLine.height)
            button.place(button.x(), button.centeredAt(BUTTON_Y))
            location.place(location.x(), location.centeredAt(LOCATION_Y))
        }
    }
}

/** 画面の要素。[Layout] で位置を決めるための目印。 */
private enum class Slot { TOP, ELAPSED, STATE, AUX, BUTTON, LOCATION }

// UI 画像から測った、システムバーを除いた画面の高さに対する各要素の縦の中心の位置と、画面の幅に対する録音ボタンの直径
private const val TOP_Y = 0.084f
private const val ELAPSED_Y = 0.489f
private const val STATE_Y = 0.542f
private const val BUTTON_Y = 0.835f
private const val LOCATION_Y = 0.915f
private const val BUTTON_DIAMETER = 0.156f

/** 上段。イヤホンのアイコンに接続の印のドットを重ね、接続状態と、接続中なら左右の電池を並べる。 */
@Composable
private fun ConnectionBar(connection: Connection, battery: Battery?) {
    val context = LocalContext.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        EarbudsIcon(connection)
        Spacer(Modifier.width(12.dp))
        Text(StatusText.connectionText(context, connection), style = MaterialTheme.typography.titleSmall)
        battery?.let {
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(1.dp).height(16.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Spacer(Modifier.width(12.dp))
            BatteryLevel("L", it.left)
            Spacer(Modifier.width(12.dp))
            BatteryLevel("R", it.right)
        }
    }
}

/** 左右のイヤホンの絵。右下のドットは、接続済みで緑の点灯、接続中で緑の点滅、未接続・失敗で赤。 */
@Composable
private fun EarbudsIcon(connection: Connection) {
    val dotColor = if (connection == Connection.CONNECTED || connection == Connection.CONNECTING) ConnectedGreen else RecordRed
    val blink = if (connection == Connection.CONNECTING) {
        val transition = rememberInfiniteTransition(label = "dot")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.2f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
            label = "dotAlpha",
        ).value
    } else {
        1f
    }
    val plate = MaterialTheme.colorScheme.surfaceContainerHighest
    val bud = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(34.dp)) {
        drawCircle(plate)
        // 左右それぞれ、丸い頭と下へ伸びる軸
        val head = size.minDimension * 0.11f
        val stemWidth = size.minDimension * 0.09f
        for (x in listOf(size.width * 0.38f, size.width * 0.62f)) {
            val top = size.height * 0.34f
            drawCircle(bud, radius = head, center = Offset(x, top))
            drawRoundRect(
                bud,
                topLeft = Offset(x - stemWidth / 2, top),
                size = Size(stemWidth, size.height * 0.32f),
                cornerRadius = CornerRadius(stemWidth / 2),
            )
        }
        val dot = size.minDimension * 0.12f
        val dotCenter = Offset(size.width - dot, size.height - dot)
        drawCircle(plate, radius = dot * 1.4f, center = dotCenter)
        drawCircle(dotColor, radius = dot, center = dotCenter, alpha = blink)
    }
}

/** 片耳の電池。残量の段（docs/design.md「電池の絵」）で絵を選ぶ。0・無い耳は絵を出さず `--`。 */
@Composable
private fun BatteryLevel(side: String, percent: Int?) {
    val tier = BatteryTier.of(percent)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(side, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tier == BatteryTier.NONE || percent == null) {
            Text("--", style = MaterialTheme.typography.bodyMedium)
        } else {
            BatteryIcon(tier)
            Text(stringResource(R.string.label_battery, percent), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun BatteryIcon(tier: BatteryTier) {
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val fill = if (tier == BatteryTier.LOW) RecordRed else MaterialTheme.colorScheme.onSurface
    val level = when (tier) {
        BatteryTier.FULL -> 1f
        BatteryTier.MID -> 0.65f
        BatteryTier.LOW -> 0.2f
        BatteryTier.NONE -> 0f
    }
    Canvas(Modifier.size(width = 24.dp, height = 12.dp)) {
        val stroke = 1.2.dp.toPx()
        val nub = 2.dp.toPx()
        val body = Size(size.width - nub, size.height)
        drawRoundRect(outline, size = body, cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(stroke))
        drawRect(outline, topLeft = Offset(body.width, size.height * 0.3f), size = Size(nub, size.height * 0.4f))
        val inset = stroke + 1.dp.toPx()
        drawRect(
            fill,
            topLeft = Offset(inset, inset),
            size = Size((body.width - inset * 2) * level, body.height - inset * 2),
        )
    }
}

/** 中央の録音状態。録音中は赤い丸を付けて赤で出す。 */
@Composable
private fun StateLine(text: String, recording: Boolean) {
    val color = if (recording) RecordRed else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (recording) Box(Modifier.size(12.dp).background(RecordRed, CircleShape))
        Text(text, style = stateStyle(), color = color, textAlign = TextAlign.Center)
    }
}

/** 録音状態の文字の大きさ。補助の文字はこれを基準にする。 */
@Composable
private fun stateStyle() = MaterialTheme.typography.titleMedium

/**
 * 録音の開始と停止を同じ位置で切り替える丸いボタン。大きさは呼ぶ側が決め、中の記号はそれに比例させる。
 * 開始できるときは赤い丸にマイク、録音中は灰色の丸に四角、押せないときは薄い色。
 */
@Composable
private fun RecordButton(recording: Boolean, canStart: Boolean, onStart: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val enabled = recording || canStart
    val description = stringResource(if (recording) R.string.action_stop else R.string.action_start)
    // 赤は配色ではなく録音の記号として使う
    val color = if (recording) StopGray else RecordRed
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (enabled) color else color.copy(alpha = DISABLED_ALPHA))
            .clickable(enabled = enabled, role = Role.Button, onClick = if (recording) onStop else onStart)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val mark = if (enabled) ComposeColor.White else ComposeColor.White.copy(alpha = DISABLED_ALPHA)
        if (recording) {
            Box(Modifier.fillMaxSize(1f / 3).background(mark, RoundedCornerShape(3.dp)))
        } else {
            Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.fillMaxSize(0.5f), tint = mark)
        }
    }
}

private val RecordRed = ComposeColor(0xFFE5321E)
private val StopGray = ComposeColor(0xFF3C3C3E)
private val ConnectedGreen = ComposeColor(0xFF34C759)
private const val DISABLED_ALPHA = 0.38f
private const val AUX_SCALE = 0.75f
