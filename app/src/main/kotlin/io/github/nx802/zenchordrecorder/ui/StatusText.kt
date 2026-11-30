package io.github.nx802.zenchordrecorder.ui

import android.content.Context
import androidx.annotation.StringRes
import io.github.nx802.zenchordrecorder.R
import io.github.nx802.zenchordrecorder.core.recording.Failure
import io.github.nx802.zenchordrecorder.core.recording.RecorderState

/** 上段に出す接続状態（docs/design.md「画面」）。 */
enum class Connection { CONNECTING, CONNECTED, DISCONNECTED, FAILED }

/** 録音状態の下に出す補助の文字の1行。受信数は数を含むので文言の ID と分ける。 */
sealed interface Aux {
    data class Text(@StringRes val id: Int) : Aux
    data class Packets(val count: Int) : Aux
}

/** 状態を利用者に見せる文言にする（docs/design.md「画面」）。画面と通知で同じ文言を使う。 */
object StatusText {
    /** 上段の接続状態。上段はどの状態でも出す。 */
    fun connection(state: RecorderState): Connection = when (state) {
        RecorderState.Idle, RecorderState.Disconnected -> Connection.DISCONNECTED
        RecorderState.Searching, RecorderState.Connecting -> Connection.CONNECTING
        RecorderState.Connected, RecorderState.Starting, is RecorderState.Recording, is RecorderState.Stopping -> Connection.CONNECTED
        is RecorderState.Saved -> if (state.connected) Connection.CONNECTED else Connection.DISCONNECTED
        is RecorderState.Interrupted -> Connection.DISCONNECTED
        is RecorderState.Failed -> if (state.connected) Connection.CONNECTED else Connection.FAILED
    }

    fun connectionText(context: Context, connection: Connection): String = context.getString(
        when (connection) {
            Connection.CONNECTING -> R.string.connection_connecting
            Connection.CONNECTED -> R.string.connection_connected
            Connection.DISCONNECTED -> R.string.connection_disconnected
            Connection.FAILED -> R.string.connection_failed
        },
    )

    /** 中央の録音状態の文言。どの状態でも短い1語で、説明は [aux] に出す。 */
    @StringRes
    fun title(state: RecorderState): Int = when (state) {
        RecorderState.Idle -> R.string.state_idle
        RecorderState.Searching, RecorderState.Connecting -> R.string.connection_connecting
        RecorderState.Connected -> R.string.state_ready
        RecorderState.Disconnected -> R.string.connection_disconnected
        RecorderState.Starting -> R.string.state_starting
        is RecorderState.Recording -> R.string.state_recording
        is RecorderState.Stopping -> R.string.state_stopping
        is RecorderState.Saved -> R.string.state_saved
        is RecorderState.Interrupted -> R.string.state_interrupted
        is RecorderState.Failed -> if (state.connected) R.string.state_failed else R.string.connection_failed
    }

    /** 録音状態の下に並べる補助の文字。上から順に並べる。 */
    fun aux(state: RecorderState): List<Aux> = when (state) {
        is RecorderState.Recording -> listOf(Aux.Packets(state.packets))
        is RecorderState.Stopping -> listOf(Aux.Packets(state.packets))
        is RecorderState.Saved -> listOf(Aux.Packets(state.packets))
        is RecorderState.Interrupted -> listOf(Aux.Text(R.string.state_failed_kept), Aux.Packets(state.packets))
        is RecorderState.Failed -> listOfNotNull(
            Aux.Text(failure(state.reason)),
            Aux.Text(R.string.state_failed_kept).takeIf { state.fileName != null },
        )
        else -> emptyList()
    }

    fun text(context: Context, aux: Aux): String = when (aux) {
        is Aux.Text -> context.getString(aux.id)
        is Aux.Packets -> context.getString(R.string.label_packets, aux.count)
    }

    /** 経過時間。進むのは録音中・停止待ちだけで、ほかは 0。 */
    fun elapsedMillis(state: RecorderState): Long = when (state) {
        is RecorderState.Recording -> state.elapsedMillis
        is RecorderState.Stopping -> state.elapsedMillis
        else -> 0
    }

    fun elapsed(millis: Long): String {
        val seconds = millis / 1000
        return "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    private fun failure(reason: Failure) = when (reason) {
        Failure.NO_RESPONSE -> R.string.failure_no_response
        Failure.CANNOT_SAVE -> R.string.failure_cannot_save
        Failure.BLUETOOTH_OFF -> R.string.failure_bluetooth_off
        Failure.PERMISSION_DENIED -> R.string.failure_permission_denied
        Failure.DEVICE_NOT_FOUND -> R.string.failure_device_not_found
        Failure.MULTIPLE_DEVICES -> R.string.failure_multiple_devices
        Failure.CONNECT_FAILED -> R.string.failure_connect_failed
        Failure.SERVICE_MISSING -> R.string.failure_service_missing
        Failure.SUBSCRIBE_FAILED -> R.string.failure_subscribe_failed
        Failure.MTU_TOO_SMALL -> R.string.failure_mtu_too_small
    }
}
