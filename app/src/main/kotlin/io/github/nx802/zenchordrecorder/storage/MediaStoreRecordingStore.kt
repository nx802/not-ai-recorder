package io.github.nx802.zenchordrecorder.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import io.github.nx802.zenchordrecorder.core.container.RecordingSink
import io.github.nx802.zenchordrecorder.core.recording.OpenedRecording
import io.github.nx802.zenchordrecorder.core.recording.RecordingNames
import io.github.nx802.zenchordrecorder.core.recording.RecordingStore
import io.github.nx802.zenchordrecorder.core.recording.SavedRecordings
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDateTime

/**
 * 録音を共有領域の `Recordings/Zenchord/` に作る（docs/requirements.md R4、docs/design.md「書き込みと同期」）。
 * IS_PENDING は付けない。プロセスが落ちても、書けた分がほかのアプリから見えるまま残るようにするため。
 * 保存したあとの改名は表示名を変えて行う（docs/design.md「ファイル名」）。自分が作ったファイルなので権限は要らない。
 * 曲名（TITLE）は、作るときも改名のときも、表示名から拡張子を除いたものにする。プレイヤーは曲名を出すため。
 */
class MediaStoreRecordingStore(private val resolver: ContentResolver) : RecordingStore, SavedRecordings {
    private val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val relativePath = "${Environment.DIRECTORY_RECORDINGS}/Zenchord/"

    override fun create(): OpenedRecording {
        val name = RecordingNames.forStart(LocalDateTime.now(), ::exists)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.TITLE, titleOf(name))
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("録音のエントリーを作れません")
        val descriptor = try {
            resolver.openFileDescriptor(uri, "w") ?: throw IOException("録音のファイルを開けません")
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e as? IOException ?: IOException(e)
        }
        // 名前が重なると MediaStore が名前を変えることがあるので、実際に付いた名前を読み直す
        val actual = displayName(uri) ?: name
        if (actual != name) syncTitle(uri, actual)
        return OpenedRecording(actual, FileDescriptorSink(descriptor))
    }

    /** 自分が作った録音だけが見える（読み取りの権限を持たないため）。 */
    override fun exists(fileName: String): Boolean = find(fileName) != null

    override fun rename(fileName: String, newName: String): String {
        val uri = find(fileName) ?: throw IOException("改名する録音が見つかりません")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
            put(MediaStore.Audio.Media.TITLE, titleOf(newName))
        }
        val updated = try {
            resolver.update(uri, values, null, null)
        } catch (e: RuntimeException) {
            throw IOException(e)
        }
        if (updated == 0) throw IOException("録音を改名できません")
        // 見えないファイルと名前が重なると MediaStore が名前を変えることがあるので、実際に付いた名前を読み直す
        val actual = displayName(uri) ?: newName
        if (actual != newName) syncTitle(uri, actual)
        return actual
    }

    /**
     * MediaStore が付け直した名前に曲名を合わせる。表示名はもう決まっているので、失敗しても録音の作成・改名は失敗にしない
     * （曲名が古いまま残るだけで、録音は失われない）。
     */
    private fun syncTitle(uri: android.net.Uri, fileName: String) {
        val values = ContentValues().apply { put(MediaStore.Audio.Media.TITLE, titleOf(fileName)) }
        try {
            resolver.update(uri, values, null, null)
        } catch (e: RuntimeException) {
            // 上のとおり、失敗にしない
        }
    }

    private fun titleOf(fileName: String): String = fileName.substringBeforeLast('.')

    private fun find(name: String): android.net.Uri? = resolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID),
        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
        arrayOf(name, relativePath),
        null,
    )?.use { if (it.moveToFirst()) ContentUris.withAppendedId(collection, it.getLong(0)) else null }

    private fun displayName(uri: android.net.Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private companion object {
        /** RFC 7845 §9 の推奨 */
        const val MIME_TYPE = "audio/ogg"
    }
}

private class FileDescriptorSink(private val descriptor: ParcelFileDescriptor) : RecordingSink {
    private val out = FileOutputStream(descriptor.fileDescriptor)

    override fun write(bytes: ByteArray) = out.write(bytes)

    override fun sync() {
        out.flush()
        descriptor.fileDescriptor.sync()
    }

    override fun close() {
        try {
            out.close()
        } finally {
            descriptor.close()
        }
    }
}
