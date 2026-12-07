package com.singlab.ktv.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.singlab.ktv.audio.AudioMixer
import com.singlab.ktv.audio.BackingPlayback
import com.singlab.ktv.audio.BackingTrack
import com.singlab.ktv.audio.KaraokeAudioEngine
import com.singlab.ktv.audio.PitchDetector
import com.singlab.ktv.audio.PitchFrame
import com.singlab.ktv.audio.ScoreEngine
import com.singlab.ktv.audio.ScoreResult
import com.singlab.ktv.data.SongEntity
import com.singlab.ktv.data.SongLibrary
import com.singlab.ktv.data.SongRepository
import com.singlab.ktv.data.SettingsRepository
import com.singlab.ktv.lyric.EmbeddedSubtitleExtractor
import com.singlab.ktv.lyric.LyricGenerator
import com.singlab.ktv.lyric.LyricParser
import com.singlab.ktv.lyric.LyricLine
import com.singlab.ktv.lyric.RecognizedLine
import com.singlab.ktv.lyric.SubtitleImporter
import com.singlab.ktv.util.Permissions
import com.singlab.ktv.util.ShareUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SongRepository(application)
    private val settingsRepository = SettingsRepository(application)
    private val audioEngine = KaraokeAudioEngine(application, repository)
    val player: ExoPlayer = ExoPlayer.Builder(application).build()

    private val query = MutableStateFlow("")
    val songs = query.flatMapLatest { repository.songs(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val libraries = repository.libraries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.singlab.ktv.data.KtvSettings())

    private val _selectedSong = MutableStateFlow<SongEntity?>(null)
    val selectedSong = _selectedSong.asStateFlow()

    private val _status = MutableStateFlow("请选择歌曲开始演唱")
    val status = _status.asStateFlow()

    private val _isPreparing = MutableStateFlow(false)
    val isPreparing = _isPreparing.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording = _isRecording.asStateFlow()

    private val _isGeneratingLyrics = MutableStateFlow(false)
    val isGeneratingLyrics = _isGeneratingLyrics.asStateFlow()

    private val _score = MutableStateFlow<ScoreResult?>(null)
    val score = _score.asStateFlow()

    private val _playerPosition = MutableStateFlow(0L)
    val playerPosition = _playerPosition.asStateFlow()

    private val _lyricLines = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyricLines = _lyricLines.asStateFlow()

    private val _partialLyric = MutableStateFlow("")
    val partialLyric = _partialLyric.asStateFlow()

    private val _lastRecording = MutableStateFlow<File?>(null)
    val lastRecording = _lastRecording.asStateFlow()

    // 评分完成后进入“待确认保存”状态，由用户决定保存或丢弃
    private val _pendingReview = MutableStateFlow(false)
    val pendingReview = _pendingReview.asStateFlow()

    // 等待权限授予后自动继续的动作：录音 / 生成字幕
    private var pendingAction: PendingAction? = null
    private enum class PendingAction { RECORD, LYRICS }

    private var backingTrack: BackingTrack? = null
    private var backingPlayback: BackingPlayback? = null
    private var mixer: AudioMixer? = null
    private var currentRecordingFile: File? = null
    private var referenceFrames: List<PitchFrame> = emptyList()
    // 混音线程会写入，评分/UI 线程会读取，用线程安全集合避免并发修改崩溃
    private val singerFrames = java.util.Collections.synchronizedList(mutableListOf<PitchFrame>())
    private var rebuildJob: Job? = null

    private var lyricGenerator: LyricGenerator? = null
    private var lyricJob: Job? = null
    private var lyricsJob: Job? = null
    private val lyricEntries = mutableListOf<RecognizedLine>()
    private var lyricSaving = false

    private val positionJob = viewModelScope.launch {
        while (isActive) {
            _playerPosition.value = player.currentPosition
            delay(200L)
        }
    }

    fun setSearchKeyword(value: String) {
        query.value = value
    }

    fun addLibrary(uri: Uri) {
        viewModelScope.launch {
            _status.value = "正在导入曲库文件夹..."
            val uriString = repository.addLibrary(uri)
            repository.scanLibrary(uriString)
            _status.value = "曲库文件夹已添加"
        }
    }

    fun removeLibrary(library: SongLibrary) {
        viewModelScope.launch {
            repository.removeLibrary(library)
            repository.scanAll()
            _status.value = "已移除曲库：${library.displayName}"
        }
    }

    fun scanAll() {
        viewModelScope.launch {
            _status.value = "正在扫描媒体库..."
            repository.scanAll()
            _status.value = "扫描完成"
        }
    }

    fun openSong(song: SongEntity) {
        _selectedSong.value = song
        _score.value = null
        _lyricLines.value = emptyList()
        _partialLyric.value = ""
        lyricEntries.clear()
        singerFrames.clear()
        referenceFrames = emptyList()
        backingTrack = null
        backingPlayback?.stop()
        backingPlayback = null
        rebuildJob?.cancel()
        lyricsJob?.cancel()
        loadSavedLyrics(song)
        prepareKaraoke(song)
    }

    private fun loadSavedLyrics(song: SongEntity) {
        lyricsJob = viewModelScope.launch {
            // 优先加载 Room 中已保存的字幕
            val saved = repository.lyrics(song.id).firstOrNull()
            if (saved != null && LyricParser.parse(saved.lrc).isNotEmpty()) {
                setLyrics(saved.lrc)
                _status.value = "已加载保存的字幕"
                return@launch
            }
            // 其次尝试媒体内嵌字幕轨（srt/vtt/tx3g），命中率远高于语音识别
            val embedded = withContext(Dispatchers.IO) {
                EmbeddedSubtitleExtractor.extract(getApplication(), Uri.parse(song.uri))
            }
            if (embedded != null && LyricParser.parse(embedded).isNotEmpty()) {
                setLyrics(embedded)
                _status.value = "已从媒体内嵌字幕轨加载字幕"
                // 持久化，下次直接读取
                repository.saveLyric(song.id, embedded, source = "embedded")
            }
        }
    }

    private fun setLyrics(lrc: String) {
        _lyricLines.value = LyricParser.parse(lrc)
    }

    private fun prepareKaraoke(song: SongEntity) {
        viewModelScope.launch {
            _isPreparing.value = true
            _status.value = "正在生成伴奏，请稍候..."
            try {
                val suppression = settings.value.vocalSuppression
                backingTrack = audioEngine.prepareBacking(song, suppression)
                _status.value = "伴奏已就绪，可以开始演唱"
            } catch (e: Exception) {
                backingTrack = null
                _status.value = "伴奏生成失败，将使用原声：${e.message ?: "未知错误"}"
            }
            startVideoWithBacking(song, seekToStart = true)
            _isPreparing.value = false
        }
    }

    /**
     * 统一播放入口：ExoPlayer 始终播放原始媒体（保留 MKV/MP4 视频画面）作为时钟，
     * 有伴奏时静音播放器音量、由 BackingPlayback 输出已压制人声的伴奏；
     * 无伴奏时恢复正常音量播放原声。
     */
    private fun startVideoWithBacking(song: SongEntity, seekToStart: Boolean, resumePosition: Long = 0L) {
        backingPlayback?.stop()
        backingPlayback = null
        val track = backingTrack
        player.setMediaItem(MediaItem.fromUri(Uri.parse(song.uri)))
        if (track != null) {
            // 有伴奏：播放器静音只负责画面与时钟，声音走独立伴奏通道
            player.volume = 0f
        } else {
            player.volume = settings.value.originalVolume.coerceIn(0f, 1f)
        }
        player.prepare()
        if (seekToStart) player.seekTo(0) else player.seekTo(resumePosition)
        player.play()

        if (track != null) {
            val playback = BackingPlayback(
                track.file, track.dataOffset, track.sampleRate
            ) { player.currentPosition }
            playback.volume = settings.value.originalVolume
            try {
                playback.start()
                backingPlayback = playback
            } catch (e: Exception) {
                // 独立伴奏启动失败时退回原声，保证至少能播放
                player.volume = settings.value.originalVolume.coerceIn(0f, 1f)
                _status.value = "伴奏播放失败，已切回原声：${e.message ?: "未知错误"}"
            }
        }
    }

    fun replayFromStart() {
        // 有伴奏时播放器保持静音，声音由 BackingPlayback 输出（它会跟随进度回到开头）
        if (backingTrack == null) player.volume = settings.value.originalVolume.coerceIn(0f, 1f)
        player.seekTo(0)
        player.play()
    }

    fun pauseOrPlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun startRecording() {
        val song = _selectedSong.value ?: return
        if (mixer?.isRunning == true) return
        // 权限不足：请求权限并挂起本次动作，授予后自动继续（此前只提示不请求，表现为“点了没反应”）
        if (!Permissions.hasMic(getApplication())) {
            pendingAction = PendingAction.RECORD
            _status.value = "正在请求麦克风权限，请允许..."
            permissionRequestNeeded = true
            return
        }
        _pendingReview.value = false
        viewModelScope.launch {
            val track = backingTrack
            if (track == null) {
                _status.value = "伴奏尚未准备好，请稍候重试"
                return@launch
            }

            try {
                synchronized(singerFrames) { singerFrames.clear() }
                val file = repository.newRecordingFile(song.id)
                currentRecordingFile = file
                // 录音时暂停独立伴奏通道，避免与混音耳返双重播放伴奏
                backingPlayback?.stop()
                backingPlayback = null
                // 位置基准统一用 ExoPlayer 的播放进度，歌词高亮、混音、评分三者完全对齐。
                mixer = audioEngine.createMixer(track, settings.value, { player.currentPosition }) { elapsed, samples ->
                    val pitch = PitchDetector.detectPitch(samples, track.sampleRate)
                    if (pitch != null && pitch.confidence >= 0.28f) {
                        synchronized(singerFrames) {
                            singerFrames += PitchFrame(elapsed, pitch.hz, pitch.confidence)
                        }
                    }
                }
                // 播放器保持静音（画面+时钟），伴奏与混音由 mixer 的 AudioTrack 输出
                player.volume = 0f
                player.seekTo(0)
                mixer?.start(file)
                player.play()
                _isRecording.value = true
                _status.value = "录音已开始，唱完后点击停止并评分"
            } catch (e: Exception) {
                _status.value = "录音启动失败：${e.message ?: "未知错误"}"
                _isRecording.value = false
                mixer = null
                // 恢复伴奏通道
                backingTrack?.let { t ->
                    val pb = BackingPlayback(t.file, t.dataOffset, t.sampleRate) { player.currentPosition }
                    pb.volume = settings.value.originalVolume
                    runCatching { pb.start(); backingPlayback = pb }
                }
            }
        }
        // 参考音高分析放到后台，不再阻塞录音启动（此前同步分析整首歌导致按钮像“没反应”）
        if (referenceFrames.isEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { referenceFrames = audioEngine.buildReferenceProfile(song) }
            }
        }
    }

    /** 权限请求事件：由 Activity 观察并发起系统授权弹窗。 */
    private val _permissionRequest = MutableStateFlow(false)
    val permissionRequest = _permissionRequest.asStateFlow()
    private var permissionRequestNeeded: Boolean
        get() = _permissionRequest.value
        set(value) { _permissionRequest.value = value }

    /** 权限请求结果回调，若之前有待继续的动作则自动重试。 */
    fun onPermissionResult(granted: Boolean) {
        _permissionRequest.value = false
        if (!granted) {
            pendingAction = null
            _status.value = "未获得麦克风权限，无法录音或识别字幕"
            return
        }
        when (pendingAction) {
            PendingAction.RECORD -> {
                pendingAction = null
                startRecording()
            }
            PendingAction.LYRICS -> {
                pendingAction = null
                generateLyrics()
            }
            null -> Unit
        }
    }

    fun stopRecording() {
        val elapsed = mixer?.stop() ?: 0L
        mixer = null
        _isRecording.value = false
        if (_selectedSong.value == null) return
        val result = synchronized(singerFrames) { ScoreEngine.score(singerFrames, referenceFrames) }
        _score.value = result
        // 录音结束后恢复独立伴奏通道（保留视频画面）
        val song = _selectedSong.value
        if (song != null && backingTrack != null) {
            startVideoWithBacking(song, seekToStart = false, resumePosition = player.currentPosition)
        }
        // 记录本轮结果，交给用户确认保存或丢弃，不再静默保存
        pendingElapsedMs = elapsed
        pendingScore = result
        _pendingReview.value = true
        _status.value = "本轮得分：${result.score} 分，请选择保存或丢弃"
    }

    private var pendingElapsedMs: Long = 0L
    private var pendingScore: ScoreResult? = null

    /** 确认保存：保存分数与录音文件，之后可分享。 */
    fun confirmSaveRecording() {
        val song = _selectedSong.value ?: return
        val result = pendingScore ?: run {
            _pendingReview.value = false
            return
        }
        _pendingReview.value = false
        viewModelScope.launch {
            repository.saveScore(song.id, result.score, result.toJson())
            val file = currentRecordingFile
            if (file != null && file.exists()) {
                repository.saveRecording(song.id, file, pendingElapsedMs, result.score)
                _lastRecording.value = file
                _status.value = "录音已保存，可点击“分享录音”"
            } else {
                _status.value = "录音文件不存在，仅保存了分数"
            }
        }
    }

    /** 丢弃本次录音：删除临时文件，不保存分数与记录。 */
    fun discardRecording() {
        _pendingReview.value = false
        currentRecordingFile?.let { file ->
            runCatching { if (file.exists()) file.delete() }
        }
        currentRecordingFile = null
        _score.value = null
        _status.value = "已丢弃本次录音"
    }

    fun shareLastRecording() {
        val context = getApplication<Application>()
        val file = _lastRecording.value
        if (file == null) {
            _status.value = "还没有可分享的录音"
            return
        }
        ShareUtil.shareRecording(context, file)
    }

    /** 从用户选择的 LRC/SRT/VTT 文件导入字幕并保存，不依赖语音识别服务。 */
    fun importSubtitle(uri: Uri) {
        val song = _selectedSong.value
        if (song == null) {
            _status.value = "请先选择歌曲再导入字幕"
            return
        }
        viewModelScope.launch {
            _status.value = "正在读取字幕文件..."
            val raw = withContext(Dispatchers.IO) {
                SubtitleImporter.readText(getApplication(), uri)
            }
            if (raw.isNullOrBlank()) {
                _status.value = "字幕文件读取失败或为空"
                return@launch
            }
            val lrc = SubtitleImporter.toLrc(raw)
            if (lrc.isBlank() || LyricParser.parse(lrc).isEmpty()) {
                _status.value = "字幕文件没有可识别的时间轴（支持 LRC/SRT/VTT）"
                return@launch
            }
            repository.saveLyric(song.id, lrc, source = "imported")
            setLyrics(lrc)
            _status.value = "字幕已导入并保存，下次播放直接显示"
        }
    }

    fun generateLyrics() {
        val song = _selectedSong.value ?: return
        val context = getApplication<Application>()
        if (!Permissions.hasMic(context)) {
            pendingAction = PendingAction.LYRICS
            _status.value = "正在请求麦克风权限，请允许..."
            permissionRequestNeeded = true
            return
        }
        if (!LyricGenerator.isAvailable(context)) {
            // 系统无语音识别服务时不再卡死，提示可靠的替代方案
            _status.value = "系统无语音识别服务，请点“导入字幕文件”加载 LRC/SRT/VTT"
            return
        }

        lyricGenerator?.destroy()
        lyricJob?.cancel()
        lyricEntries.clear()
        lyricSaving = false
        _partialLyric.value = ""
        _lyricLines.value = emptyList()

        val generator = LyricGenerator(
            context = context,
            language = settings.value.lyricLanguage,
            onPartial = { _partialLyric.value = it },
            onLine = { line: RecognizedLine ->
                lyricEntries += line
                _lyricLines.value = LyricParser.parse(LyricParser.toLrc(lyricEntries))
            },
            onError = { message -> _status.value = message }
        )
        lyricGenerator = generator
        _isGeneratingLyrics.value = true
        // 生成字幕必须听原唱（带人声）：停掉伴奏通道，原始媒体恢复正常音量
        backingPlayback?.stop()
        backingPlayback = null
        player.setMediaItem(MediaItem.fromUri(Uri.parse(song.uri)))
        player.volume = 1f
        player.prepare()
        player.seekTo(0)
        player.play()
        generator.start()
        _status.value = "第一遍识别中，请保持安静只播放原唱，系统会自动连续识别..."

        lyricJob = viewModelScope.launch {
            while (isActive) {
                delay(250L)
                _playerPosition.value = player.currentPosition
                if (player.playbackState == Player.STATE_ENDED) break
            }
            finishLyricGeneration()
        }
    }

    fun stopLyricGeneration() {
        lyricJob?.cancel()
        finishLyricGeneration()
    }

    private fun finishLyricGeneration() {
        if (lyricSaving) return
        lyricSaving = true
        runCatching { lyricGenerator?.cancel() }
        runCatching { lyricGenerator?.destroy() }
        lyricGenerator = null
        _isGeneratingLyrics.value = false
        _partialLyric.value = ""
        // 恢复伴奏播放（若之前伴奏已就绪），保留视频画面
        val song = _selectedSong.value
        if (song != null) {
            startVideoWithBacking(song, seekToStart = true)
        }

        val lrc = LyricParser.toLrc(lyricEntries)
        val lineCount = LyricParser.parse(lrc).size
        if (lineCount == 0) {
            _status.value = "没有识别到可保存的字幕"
            return
        }

        val songId = _selectedSong.value?.id ?: return
        viewModelScope.launch {
            repository.saveLyric(songId, lrc)
            setLyrics(lrc)
            _status.value = "字幕已生成并保存，下次播放直接显示"
        }
    }

    fun setVocalSuppression(value: Float) {
        viewModelScope.launch {
            settingsRepository.setVocalSuppression(value)
            // 压制强度改变后立即重建伴奏，无需重进歌曲（此前只存设置，无听觉变化）
            val song = _selectedSong.value ?: return@launch
            if (_isRecording.value) {
                _status.value = "压制强度已更新，下次进入歌曲生效"
                return@launch
            }
            rebuildBacking(song, value)
        }
    }

    private suspend fun rebuildBacking(song: SongEntity, suppression: Float) {
        // 合并连续的重建请求，避免并发写同一个缓存文件报错；保留最后一次的目标值
        rebuildJob?.cancel()
        val job = viewModelScope.launch {
            _isPreparing.value = true
            _status.value = "正在按新压制强度重新生成伴奏..."
            // 关键：重建前记住播放进度与状态，重建后原地恢复，而不是从头开始
            val savedPosition = player.currentPosition
            val wasPlaying = player.isPlaying
            try {
                val track = withContext(Dispatchers.IO) { audioEngine.prepareBacking(song, suppression) }
                backingTrack = track
                // 复用统一播放入口：视频画面保留、伴奏通道重建、进度原地恢复
                startVideoWithBacking(song, seekToStart = false, resumePosition = savedPosition)
                if (!wasPlaying) player.pause()
                _status.value = "伴奏已按 ${(suppression * 100).toInt()}% 压制强度更新"
            } catch (e: Exception) {
                _status.value = "伴奏更新失败：${e.message ?: "未知错误"}"
            } finally {
                _isPreparing.value = false
            }
        }
        rebuildJob = job
        job.join()
    }

    fun setOriginalVolume(value: Float) {
        // 立即作用于正在运行的混音、伴奏通道与播放器，无需重进歌曲
        mixer?.backingVolume = value
        backingPlayback?.volume = value
        // 有伴奏时播放器保持静音（声音由伴奏通道输出）；无伴奏时才用播放器音量
        if (backingTrack == null) player.volume = value.coerceIn(0f, 1f)
        viewModelScope.launch { settingsRepository.setOriginalVolume(value) }
    }

    fun setMicVolume(value: Float) {
        // 立即作用于正在运行的混音
        mixer?.micVolume = value
        viewModelScope.launch { settingsRepository.setMicVolume(value) }
    }

    fun leaveKaraoke() {
        if (_isGeneratingLyrics.value) stopLyricGeneration()
        if (_isRecording.value) stopRecording()
        backingPlayback?.stop()
        backingPlayback = null
        player.pause()
    }

    fun clearSelection() {
        _selectedSong.value = null
        backingTrack = null
        backingPlayback?.stop()
        backingPlayback = null
    }

    override fun onCleared() {
        positionJob.cancel()
        rebuildJob?.cancel()
        lyricJob?.cancel()
        lyricsJob?.cancel()
        runCatching { lyricGenerator?.destroy() }
        runCatching { mixer?.stop() }
        backingPlayback?.stop()
        player.release()
        super.onCleared()
    }
}
