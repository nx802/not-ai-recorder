package io.github.nx802.zenchordrecorder.core.protocol

/** 左右の耳の電池残量（docs/protocol.md「応答と通知」）。その耳が無いときは null。 */
data class Battery(val left: Int?, val right: Int?) {
    /** 画面に出す形。無い耳は `--`（docs/design.md「電池の問い合わせ」）。 */
    val label: String get() = "L${left ?: "--"} R${right ?: "--"}"
}

/** 電池の絵の段（docs/design.md「電池の絵」）。画面はこの段で絵を選ぶ。 */
enum class BatteryTier {
    /** 90% 以上 */
    FULL,

    /** 30〜89% */
    MID,

    /** 1〜29%。赤で描く */
    LOW,

    /** 0 か、その耳が無い。絵を出さず `--` にする */
    NONE,
    ;

    companion object {
        fun of(percent: Int?): BatteryTier = when {
            percent == null || percent <= 0 -> NONE
            percent >= 90 -> FULL
            percent >= 30 -> MID
            else -> LOW
        }
    }
}
