package com.singlab.ktv.data

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class SongRepository(private val app: Application) {
    private val database = AppDatabase.get(app)
    private val libraryDao = database.songLibraryDao()
    private val songDao = database.songDao()
    private val lyricDao = database.lyricDao()
    private val scoreDao = database.scoreDao()
    private val recordingDao = database.recordingDao()
    private val scanner = MediaScanner(app)

    val libraries: Flow<List<SongLibrary>> = libraryDao.observeLibraries()
    val latestRecording: Flow<RecordingEntity?> = recordingDao.observeLatest()

    fun songs(keyword: String = ""): Flow<List<SongEntity>> {
        return if (keyword.isBlank()) songDao.observeAll() else songDao.search(keyword)
    }

    fun lyrics(songId: String): Flow<LyricEntity?> = lyricDao.observe(songId)

    fun scores(songId: String): Flow<List<ScoreEntity>> = scoreDao.observeBySong(songId)

    fun recordings(songId: String): Flow<List<RecordingEntity>> = recordingDao.observeBySong(songId)

    suspend fun addLibrary(treeUri: Uri): String = withContext(Dispatchers.IO) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            app.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // 某些系统文件管理器不允许持久化，仍可在本次会话内使用。
        }

        val uriString = treeUri.toString()
        val displayName = try {
            DocumentsContract.getTreeDocumentId(treeUri).substringAfterLast(':')
                .ifBlank { uriString.substringAfterLast('/') }
        } catch (_: IllegalArgumentException) {
            uriString.substringAfterLast('/')
        }

        libraryDao.upsert(SongLibrary(uri = uriString, displayName = displayName))
        uriString
    }

    suspend fun removeLibrary(library: SongLibrary) = withContext(Dispatchers.IO) {
        try {
            app.contentResolver.releasePersistableUriPermission(
                Uri.parse(library.uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }
        libraryDao.deleteSongsByLibrary(library.uri)
        libraryDao.delete(library)
    }

    suspend fun scanLibrary(libraryUri: String) = withContext(Dispatchers.IO) {
        libraryDao.deleteSongsByLibrary(libraryUri)
        val songs = scanner.scanDocumentTree(Uri.parse(libraryUri))
        songDao.upsertAll(songs)
    }

    suspend fun scanAll() = withContext(Dispatchers.IO) {
        val all = mutableListOf<SongEntity>()
        val libs = libraryDao.all()
        libs.forEach { lib ->
            libraryDao.deleteSongsByLibrary(lib.uri)
            all += scanner.scanDocumentTree(Uri.parse(lib.uri))
        }
        all += scanner.scanMediaStore()
        songDao.upsertAll(all.distinctBy { it.id })
    }

    suspend fun getSong(songId: String): SongEntity? = withContext(Dispatchers.IO) {
        songDao.get(songId)
    }

    suspend fun saveLyric(songId: String, lrc: String, source: String = "speech") =
        withContext(Dispatchers.IO) {
            val song = songDao.get(songId)
            if (song != null) songDao.upsert(song.copy(hasLyric = true))
            lyricDao.save(LyricEntity(songId = songId, lrc = lrc, source = source))
        }

    suspend fun markBackingReady(songId: String) = withContext(Dispatchers.IO) {
        val song = songDao.get(songId)
        if (song != null) songDao.upsert(song.copy(hasBacking = true))
    }

    suspend fun saveScore(songId: String, score: Int, detailJson: String) =
        withContext(Dispatchers.IO) {
            scoreDao.save(ScoreEntity(songId = songId, score = score, detailJson = detailJson))
        }

    suspend fun saveRecording(
        songId: String,
        file: File,
        durationMs: Long,
        score: Int
    ) = withContext(Dispatchers.IO) {
        recordingDao.save(
            RecordingEntity(
                songId = songId,
                filePath = file.absolutePath,
                durationMs = durationMs,
                score = score
            )
        )
    }

    // 算法版本号：抵消算法/采样率策略变更后 +1，使旧缓存文件名失效强制重建
    private val backingAlgo = "v3"

    fun backingFile(songId: String, suppression: Float): File {
        val dir = File(app.filesDir, "backings").apply { mkdirs() }
        val safeId = songId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val level = (suppression * 100).toInt().coerceIn(0, 150)
        return File(dir, "${safeId}_${backingAlgo}_sup${level}.wav")
    }

    /** 压制后伴奏与原视频合成后的播放文件（MKV 容器兼容任意视频编码）。 */
    fun muxedVideoFile(songId: String): File {
        val dir = File(app.filesDir, "playback").apply { mkdirs() }
        // SAF 歌曲 ID 是整条超长 URI（含斜杠、百分号编码、空格、中文等），
        // 即使把非法字符替换成下划线，生成的文件名仍极长且可能夹带空格，
        // FFmpeg 打开这种输出路径时报 "Invalid argument"。
        // 改用短哈希名（十六进制、纯 ASCII、长度固定），与 mux 输入缓存的命名方式一致，彻底规避路径解析问题。
        val shortId = Integer.toHexString(songId.hashCode())
        return File(dir, "${shortId}_${backingAlgo}_karaoke.mkv")
    }

    fun recordingsDir(): File {
        return File(app.getExternalFilesDir(null), "Recordings").apply { mkdirs() }
    }

    fun newRecordingFile(songId: String): File {
        val safeId = songId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(recordingsDir(), "KTV_${safeId}_${System.currentTimeMillis()}.wav")
    }
}
