package com.singlab.ktv.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.BaseColumns
import java.util.Locale

class MediaScanner(private val context: Context) {

    fun scanDocumentTree(treeUri: Uri): List<SongEntity> {
        val result = mutableListOf<SongEntity>()
        val rootId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: IllegalArgumentException) {
            return result
        }
        walkTree(treeUri, rootId, result, depth = 0)
        return result
    }

    private fun walkTree(
        treeUri: Uri,
        parentId: String,
        out: MutableList<SongEntity>,
        depth: Int
    ) {
        if (depth > 12) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            OpenableColumns.DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val docId = if (idIndex >= 0) cursor.getString(idIndex) ?: continue else continue
                val name = if (nameIndex >= 0) cursor.getString(nameIndex) ?: docId else docId
                val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex) ?: "" else ""

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walkTree(treeUri, docId, out, depth + 1)
                    continue
                }
                if (!isAudioOrVideo(name, mime)) continue

                val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                out += SongEntity(
                    id = "saf|$treeUri|$docId",
                    uri = documentUri.toString(),
                    title = name.substringBeforeLast('.'),
                    artist = "文件夹曲库",
                    fileName = name,
                    path = readableSafPath(docId, name),
                    durationMs = 0L,
                    mimeType = mime.ifBlank { guessMime(name) },
                    libraryUri = treeUri.toString(),
                    addedAt = System.currentTimeMillis()
                )
            }
        }
    }

    fun scanMediaStore(): List<SongEntity> {
        val result = mutableListOf<SongEntity>()
        val projection = arrayOf(
            BaseColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.ARTIST,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.RELATIVE_PATH
        )

        val collections = listOf(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )

        collections.forEach { collection ->
            context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndex(BaseColumns._ID)
                val titleIndex = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE)
                val nameIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val durationIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                val artistIndex = cursor.getColumnIndex(MediaStore.MediaColumns.ARTIST)
                val dataIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val relativeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)

                while (cursor.moveToNext()) {
                    if (idIndex < 0) continue
                    val mediaId = cursor.getLong(idIndex)
                    val name = if (nameIndex >= 0) cursor.getString(nameIndex) ?: "" else ""
                    val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex) ?: "" else ""
                    if (!isAudioOrVideo(name, mime)) continue

                    val title = if (titleIndex >= 0) {
                        cursor.getString(titleIndex).takeIf { !it.isNullOrBlank() }
                            ?: name.substringBeforeLast('.')
                    } else {
                        name.substringBeforeLast('.')
                    }
                    val artist = if (artistIndex >= 0) cursor.getString(artistIndex) ?: "" else ""
                    val duration = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L
                    val uri = ContentUris.withAppendedId(collection, mediaId)
                    val dataPath = if (dataIndex >= 0) cursor.getString(dataIndex) ?: "" else ""
                    val relativePath = if (relativeIndex >= 0) cursor.getString(relativeIndex) ?: "" else ""
                    val readable = when {
                        dataPath.isNotBlank() -> dataPath
                        relativePath.isNotBlank() -> "内部存储/$relativePath$name"
                        else -> name
                    }

                    result += SongEntity(
                        id = "media|$collection|$mediaId",
                        uri = uri.toString(),
                        title = title,
                        artist = artist.ifBlank { "未知歌手" },
                        fileName = name,
                        path = readable,
                        durationMs = duration,
                        mimeType = mime.ifBlank { guessMime(name) },
                        libraryUri = "mediastore"
                    )
                }
            }
        }
        return result
    }

    /**
     * SAF 的 documentId 形如 "primary:Music/歌名.mp3"（外部存储）或 "raw:/storage/..."。
     * 转成用户能看懂的路径；不同机型前缀不同，取不到时退化为文件名。
     */
    private fun readableSafPath(docId: String, fileName: String): String {
        return try {
            val rawPath = when {
                docId.startsWith("raw:/") -> docId.removePrefix("raw:")
                docId.contains(':') -> docId.substringAfter(':')
                else -> docId
            }
            if (rawPath.isBlank()) fileName
            else "内部存储/$rawPath"
        } catch (_: Exception) {
            fileName
        }
    }

    private fun isAudioOrVideo(name: String, mime: String): Boolean {
        if (mime.startsWith("audio/") || mime.startsWith("video/")) return true
        return guessMime(name).let { it.startsWith("audio/") || it.startsWith("video/") }
    }

    private fun guessMime(name: String): String {
        return when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "ogg" -> "audio/ogg"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            else -> ""
        }
    }
}
