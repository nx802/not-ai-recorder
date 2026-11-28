package io.github.nx802.zenchordrecorder.diag

import io.github.nx802.zenchordrecorder.core.diag.Diagnostics

/** 診断ログの書き出し先。debug はファイルへ書き、release は何もしない（ビルドの種類ごとの DiagnosticsFactory が作る）。 */
interface AppDiagnostics : Diagnostics {
    fun close()
}
