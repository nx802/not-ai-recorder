package io.github.nx802.zenchordrecorder.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import io.github.nx802.zenchordrecorder.R

/**
 * 保存先のフォルダをファイル管理アプリで開く（docs/design.md「画面」）。
 * アプリごとに受け付ける種類が違うので、応えるアプリのある種類を順に探し、選択は Android に任せる。
 * フォルダが無くても作らない。
 */
object RecordingsFolder {
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private val TYPES = listOf("resource/folder", DocumentsContract.Document.MIME_TYPE_DIR)

    fun open(context: Context) {
        val uri = DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_AUTHORITY,
            "primary:${Environment.DIRECTORY_RECORDINGS}/Zenchord",
        )
        val intent = TYPES.asSequence()
            .map { Intent(Intent.ACTION_VIEW).setDataAndType(uri, it) }
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
        try {
            if (intent != null) return context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // 調べてから開くまでのあいだにアプリが外された
        }
        Toast.makeText(context, R.string.folder_open_failed, Toast.LENGTH_SHORT).show()
    }
}
