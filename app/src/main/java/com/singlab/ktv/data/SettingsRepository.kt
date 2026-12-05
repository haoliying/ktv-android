package com.singlab.ktv.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ktvSettingsDataStore by preferencesDataStore(name = "ktv_settings")

data class KtvSettings(
    val vocalSuppression: Float = 1f,
    val originalVolume: Float = 0.9f,
    val micVolume: Float = 1f,
    val lyricLanguage: String = "zh-CN"
)

class SettingsRepository(context: Context) {
    private val dataStore = context.applicationContext.ktvSettingsDataStore

    val settings: Flow<KtvSettings> = dataStore.data.map { prefs ->
        KtvSettings(
            vocalSuppression = prefs[KEY_SUPPRESSION] ?: 1f,
            originalVolume = prefs[KEY_ORIGINAL_VOLUME] ?: 0.9f,
            micVolume = prefs[KEY_MIC_VOLUME] ?: 1f,
            lyricLanguage = prefs[KEY_LYRIC_LANGUAGE] ?: "zh-CN"
        )
    }

    suspend fun setVocalSuppression(value: Float) = editFloat(KEY_SUPPRESSION, value)

    suspend fun setOriginalVolume(value: Float) = editFloat(KEY_ORIGINAL_VOLUME, value)

    suspend fun setMicVolume(value: Float) = editFloat(KEY_MIC_VOLUME, value)

    suspend fun setLyricLanguage(value: String) {
        dataStore.edit { it[KEY_LYRIC_LANGUAGE] = value }
    }

    private suspend fun editFloat(key: androidx.datastore.preferences.core.Preferences.Key<Float>, value: Float) {
        dataStore.edit { it[key] = value }
    }

    private companion object {
        val KEY_SUPPRESSION = floatPreferencesKey("vocal_suppression")
        val KEY_ORIGINAL_VOLUME = floatPreferencesKey("original_volume")
        val KEY_MIC_VOLUME = floatPreferencesKey("mic_volume")
        val KEY_LYRIC_LANGUAGE = stringPreferencesKey("lyric_language")
    }
}
