package io.github.nx802.zenchordrecorder.core.recording

/**
 * 画面を開いたとき・開いている間に Zenchord が通話・音声の接続につながったときに、BLE の接続を始めるか
 * （docs/design.md「画面を開いたときの自動接続」）。
 */
enum class AutoConnect {
    /** 接続を始める。 */
    CONNECT,

    /** 通話・音声の接続に Zenchord が無い。接続を始めず、そのことを表示する。 */
    NOT_ON_PHONE,

    /** すでに接続中・録音中。何もしない。 */
    NOTHING;

    companion object {
        /** 通話・音声の接続での名前（`Zenchord One`）は BLE での名前と違うので、前方一致で見る。 */
        private const val NAME_PREFIX = "Zenchord"

        /** [phoneDeviceNames] はスマホの通話・音声の接続（ヘッドセット・A2DP）で接続中の機器の名前。[state] は録音の最後の状態。 */
        fun decide(phoneDeviceNames: List<String>, state: RecorderState): AutoConnect = when {
            !state.canConnect -> NOTHING
            phoneDeviceNames.any { it.startsWith(NAME_PREFIX) } -> CONNECT
            else -> NOT_ON_PHONE
        }
    }
}
