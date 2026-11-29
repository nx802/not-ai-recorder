package io.github.nx802.zenchordrecorder.diag

import android.content.Context
import io.github.nx802.zenchordrecorder.core.diag.DiagEvent

/** release は診断ログを書かない（docs/design.md「診断ログ」）。 */
object DiagnosticsFactory {
    fun create(@Suppress("UNUSED_PARAMETER") context: Context): AppDiagnostics = object : AppDiagnostics {
        override fun record(event: DiagEvent) = Unit
        override fun close() = Unit
    }
}
