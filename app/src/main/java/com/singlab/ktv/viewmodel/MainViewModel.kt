package com.singlab.ktv.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.singlab.ktv.audio.AudioMixer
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

    private var backingTrack: BackingTrack? = null
    private var mixer: AudioMixer? = null
    private var currentRecordingFile: File? = null
    private var referenceFrames: List<PitchFrame> = emptyList()
    private val singerFrames = mutableListOf<PitchFrame>()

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
            // 有伴奏时直接播放伴奏 WAV（稳定时钟，且与混音使用同一文件/采样率）；
            // 无伴奏时退回原曲。原曲不再双重静音播放，避免两个时钟打架导致错乱。
            val playUri = backingTrack?.file?.let { Uri.fromFile(it) } ?: Uri.parse(song.uri)
            player.setMediaItem(MediaItem.fromUri(playUri))
            player.volume = 1f
            player.prepare()
            player.seekTo(0)
            player.play()
            _isPreparing.value = false
        }
    }

    fun replayFromStart() {
        player.volume = 1f
        player.seekTo(0)
        player.play()
    }

    fun pauseOrPlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun startRecording() {
        val song = _selectedSong.value ?: return
        if (mixer?.isRunning == true) return
        viewModelScope.launch {
            val track = backingTrack
            if (track == null) {
                _status.value = "伴奏尚未准备好，请稍候重试"
                return@launch
            }
            if (!Permissions.hasAll(getApplication())) {
                _status.value = "缺少录音权限，无法开始录音"
                return@launch
            }

            try {
                _status.value = "正在分析原唱音高..."
                if (referenceFrames.isEmpty()) {
                    referenceFrames = audioEngine.buildReferenceProfile(song)
                }

                singerFrames.clear()
                val file = repository.newRecordingFile(song.id)
                currentRecordingFile = file
                // 位置基准统一用 ExoPlayer 的播放进度，歌词高亮、混音、评分三者完全对齐。
                mixer = audioEngine.createMixer(track, settings.value, { player.currentPosition }) { elapsed, samples ->
                    val pitch = PitchDetector.detectPitch(samples, track.sampleRate)
                    if (pitch != null && pitch.confidence >= 0.28f) {
                        singerFrames += PitchFrame(elapsed, pitch.hz, pitch.confidence)
                    }
                }
                // 伴奏从头播放，与混音同一时刻启动
                player.volume = 1f
                player.seekTo(0)
                mixer?.start(file)
                player.play()
                _isRecording.value = true
                _status.value = "录音中，唱完后点击停止并评分"
            } catch (e: Exception) {
                _status.value = "录音启动失败：${e.message ?: "未知错误"}"
                _isRecording.value = false
                mixer = null
            }
        }
    }

    fun stopRecording() {
        val elapsed = mixer?.stop() ?: 0L
        mixer = null
        _isRecording.value = false
        val song = _selectedSong.value ?: return
        val result = ScoreEngine.score(singerFrames, referenceFrames)
        _score.value = result
        _status.value = "本轮得分：${result.score} 分"

        viewModelScope.launch {
            repository.saveScore(song.id, result.score, result.toJson())
            currentRecordingFile?.let { file ->
                if (file.exists()) {
                    repository.saveRecording(song.id, file, elapsed, result.score)
                    _lastRecording.value = file
                }
            }
        }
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

    fun generateLyrics() {
        val song = _selectedSong.value ?: return
        val context = getApplication<Application>()
        if (!Permissions.hasAll(context)) {
            _status.value = "需要麦克风权限才能生成字幕"
            return
        }
        if (!LyricGenerator.isAvailable(context)) {
            _status.value = "系统没有可用的语音识别服务"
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
        // 生成字幕必须听原唱（带人声），临时切回原始媒体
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
        // 恢复伴奏播放（若之前伴奏已就绪）
        val song = _selectedSong.value
        if (song != null) {
            val playUri = backingTrack?.file?.let { Uri.fromFile(it) } ?: Uri.parse(song.uri)
            player.setMediaItem(MediaItem.fromUri(playUri))
            player.volume = 1f
            player.prepare()
            player.seekTo(0)
            player.play()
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
        viewModelScope.launch { settingsRepository.setVocalSuppression(value) }
    }

    fun setOriginalVolume(value: Float) {
        // 立即作用于正在运行的混音，无需重进歌曲
        mixer?.backingVolume = value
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
        player.pause()
    }

    fun clearSelection() {
        _selectedSong.value = null
        backingTrack = null
    }

    override fun onCleared() {
        positionJob.cancel()
        lyricJob?.cancel()
        lyricsJob?.cancel()
        runCatching { lyricGenerator?.destroy() }
        runCatching { mixer?.stop() }
        player.release()
        super.onCleared()
    }
}
