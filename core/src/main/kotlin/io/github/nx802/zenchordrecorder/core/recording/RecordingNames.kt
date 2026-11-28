package io.github.nx802.zenchordrecorder.core.recording

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 録音のファイル名（docs/requirements.md R3）。録音開始の端末のローカル時刻で `yyyyMMdd-HHmmss.opus`。 */
object RecordingNames {
    const val EXTENSION = ".opus"
    private val FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** [exists] が同じ名前を持っていると答えるあいだ、`-2`・`-3`… を付けて探す。 */
    fun forStart(start: LocalDateTime, exists: (String) -> Boolean): String {
        val base = FORMAT.format(start)
        return generateSequence(1) { it + 1 }
            .map { n -> if (n == 1) "$base$EXTENSION" else "$base-$n$EXTENSION" }
            .first { !exists(it) }
    }
}
