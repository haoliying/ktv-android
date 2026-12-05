package com.singlab.ktv.audio

import android.content.Context
import android.net.Uri
import com.singlab.ktv.data.KtvSettings
import com.singlab.ktv.data.SongEntity
import com.singlab.ktv.data.SongRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class BackingTrack(
    val file: File,
    val pcm: PcmAudio
)

class KaraokeAudioEngine(
    private val context: Context,
    private val repository: SongRepository
) {

    suspend fun prepareBacking(song: SongEntity, suppression: Float): BackingTrack =
        withContext(Dispatchers.IO) {
            val cacheFile = repository.backingFile(song.id, suppression)
            if (!cacheFile.exists() || cacheFile.length() < 128L) {
                val decoded = AudioDecoder.decode(context, Uri.parse(song.uri))
                val supported = VocalProcessor.ensureSupportedSampleRate(decoded)
                val backing = VocalProcessor.suppressCenterVocal(supported, suppression)
                WavWriter.write(cacheFile, backing)
                repository.markBackingReady(song.id)
            }
            val pcm = AudioDecoder.decode(context, Uri.fromFile(cacheFile))
            BackingTrack(cacheFile, pcm)
        }

    suspend fun buildReferenceProfile(song: SongEntity): List<PitchFrame> =
        withContext(Dispatchers.IO) {
            val decoded = AudioDecoder.decode(context, Uri.parse(song.uri))
            val supported = VocalProcessor.ensureSupportedSampleRate(decoded)
            ScoreEngine.buildReferenceProfile(supported)
        }

    fun createMixer(
        track: BackingTrack,
        settings: KtvSettings,
        onMicFrame: (elapsedMs: Long, samples: ShortArray) -> Unit
    ): AudioMixer {
        return AudioMixer(
            sampleRate = track.pcm.sampleRate,
            backingPcm = track.pcm.pcm,
            backingVolume = settings.originalVolume,
            micVolume = settings.micVolume,
            onMicFrame = onMicFrame
        )
    }
}
