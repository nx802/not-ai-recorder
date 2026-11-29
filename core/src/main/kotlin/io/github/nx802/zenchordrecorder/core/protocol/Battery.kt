package io.github.nx802.zenchordrecorder.core.protocol

/** 左右の耳の電池残量（docs/protocol.md「応答と通知」）。その耳が無いときは null。 */
data class Battery(val left: Int?, val right: Int?) {
    /** 画面に出す形。無い耳は `--`（docs/design.md「電池の問い合わせ」）。 */
    val label: String get() = "L${left ?: "--"} R${right ?: "--"}"
}
