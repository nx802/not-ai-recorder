package io.github.nx802.zenchordrecorder.ui

import android.content.Context
import io.github.nx802.zenchordrecorder.R
import io.github.nx802.zenchordrecorder.core.recording.Failure
import io.github.nx802.zenchordrecorder.core.recording.RecorderState

/** 状態を利用者に見せる文言にする。画面と通知で同じ文言を使う。 */
object StatusText {
    fun title(context: Context, state: RecorderState): String = context.getString(
        when (state) {
            RecorderState.Idle -> R.string.state_idle
            RecorderState.Searching -> R.string.state_searching
            RecorderState.Connecting -> R.string.state_connecting
            RecorderState.Connected -> R.string.state_connected
            RecorderState.Disconnected -> R.string.state_disconnected
            RecorderState.Starting -> R.string.state_starting
            is RecorderState.Recording -> R.string.state_recording
            is RecorderState.Stopping -> R.string.state_stopping
            is RecorderState.Saved -> R.string.state_saved
            is RecorderState.Interrupted -> R.string.state_interrupted
            is RecorderState.Failed -> R.string.state_failed
        },
    )

    /** 失敗の理由と、書きかけの録音が残っていればそのこと。失敗でなければ null。 */
    fun detail(context: Context, state: RecorderState): String? {
        if (state !is RecorderState.Failed) return null
        val reason = context.getString(failure(state.reason))
        return if (state.fileName != null) "$reason\n${context.getString(R.string.state_failed_kept)}" else reason
    }

    fun fileName(state: RecorderState): String? = when (state) {
        is RecorderState.Recording -> state.fileName
        is RecorderState.Stopping -> state.fileName
        is RecorderState.Saved -> state.fileName
        is RecorderState.Interrupted -> state.fileName
        is RecorderState.Failed -> state.fileName
        else -> null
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
