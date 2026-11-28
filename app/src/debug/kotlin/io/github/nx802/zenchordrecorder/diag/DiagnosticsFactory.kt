package io.github.nx802.zenchordrecorder.diag

import android.content.Context
import android.os.SystemClock
import io.github.nx802.zenchordrecorder.core.diag.DiagEvent
import java.io.File
import java.io.IOException
import java.io.Writer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** debug は診断ログをアプリ専用の内部領域 `files/diag/` へ書く（docs/design.md「診断ログ」）。 */
object DiagnosticsFactory {
    fun create(context: Context): AppDiagnostics = FileDiagnostics(File(context.filesDir, "diag"))
}

/**
 * 接続を始めるたび・録音を始めるたびに新しいファイルにする（録音1回ごとに1ファイル）。
 * 1行は「起動からの経過ミリ秒 壁時計 出来事」。出来事は音声・通知の中身・機器の識別値を持たない。
 */
private class FileDiagnostics(private val dir: File) : AppDiagnostics {
    private var writer: Writer? = null

    override fun record(event: DiagEvent) {
        if (event is DiagEvent.StateChanged && (event.to == "Searching" || event.to == "Starting")) rotate()
        val w = writer ?: rotate() ?: return
        try {
            w.write("${SystemClock.elapsedRealtime()} ${LocalDateTime.now().format(WALL)} $event\n")
            w.flush()
        } catch (e: IOException) {
            close() // 診断ログが書けなくても録音は止めない
        }
    }

    override fun close() {
        try {
            writer?.close()
        } catch (_: IOException) {
        }
        writer = null
    }

    private fun rotate(): Writer? {
        close()
        return try {
            dir.mkdirs()
            val name = LocalDateTime.now().format(FILE) + ".log"
            File(dir, name).bufferedWriter().also { writer = it }
        } catch (e: IOException) {
            null
        }
    }

    private companion object {
        val WALL: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME
        val FILE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
    }
}
