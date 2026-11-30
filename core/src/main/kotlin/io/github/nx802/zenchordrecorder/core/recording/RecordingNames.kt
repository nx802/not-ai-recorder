package io.github.nx802.zenchordrecorder.core.recording

import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 録音のファイル名（docs/requirements.md R3、docs/design.md「ファイル名」）。
 * 既定は録音開始の端末のローカル時刻で `yyyyMMdd-HHmmss.opus`。保存したあと、入力した名前に改名できる。
 */
object RecordingNames {
    const val EXTENSION = ".opus"
    private val FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** ファイル名に使えない文字。`_` に置き換える。 */
    private val UNUSABLE = Regex("""[/\\:*?"<>|]""")

    /** [exists] が同じ名前を持っていると答えるあいだ、`-2`・`-3`… を付けて探す。 */
    fun forStart(start: LocalDateTime, exists: (String) -> Boolean): String = numbered(FORMAT.format(start), exists)

    /**
     * 保存した [fileName] の録音を、ダイアログに入力した [input] の名前に変える。
     * 入力が空・既定の名前のままなら改名しない。改名できなければ [fileName] のまま残す。
     */
    fun rename(saved: SavedRecordings, fileName: String, input: String): Renamed {
        val base = input.trim().removeSuffix(EXTENSION).trim().replace(UNUSABLE, "_")
        if (base.isEmpty()) return Renamed(fileName, failed = false)
        // 改名する録音そのものは同じ名前として数えない
        val name = numbered(base) { it != fileName && saved.exists(it) }
        if (name == fileName) return Renamed(fileName, failed = false)
        return try {
            Renamed(saved.rename(fileName, name), failed = false)
        } catch (e: IOException) {
            Renamed(fileName, failed = true)
        }
    }

    /** 曲名（OpusTags の TITLE）。ファイル名から拡張子を除いたもの。プレイヤーは表示名ではなく曲名を出すため。 */
    fun titleOf(fileName: String): String = fileName.substringBeforeLast('.')

    private fun numbered(base: String, exists: (String) -> Boolean): String = generateSequence(1) { it + 1 }
        .map { n -> if (n == 1) "$base$EXTENSION" else "$base-$n$EXTENSION" }
        .first { !exists(it) }
}

/** 改名の結果。[fileName] は保存先での名前。改名できなければ元の名前のままで、[failed] が立つ。 */
data class Renamed(val fileName: String, val failed: Boolean)
