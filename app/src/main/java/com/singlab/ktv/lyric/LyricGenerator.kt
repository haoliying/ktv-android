package com.singlab.ktv.lyric

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class LyricGenerator(
    context: Context,
    private val language: String,
    private val onPartial: (String) -> Unit,
    private val onLine: (RecognizedLine) -> Unit,
    private val onError: (String) -> Unit
) {
    private val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
    private var sessionStartMs = 0L
    private var lastEndMs = 0L
    private var lastCumulativeText = ""

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isBlank()) return

            val fresh = if (lastCumulativeText.isNotEmpty() && text.startsWith(lastCumulativeText)) {
                text.removePrefix(lastCumulativeText).trim()
            } else {
                text
            }

            val now = SystemClock.elapsedRealtime() - sessionStartMs
            if (fresh.isNotBlank()) {
                onLine(RecognizedLine(lastEndMs, now, fresh))
                lastEndMs = now
            }
            lastCumulativeText = text
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotBlank()) onPartial(text)
        }

        override fun onError(error: Int) {
            onError(errorMessage(error))
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    init {
        recognizer.setRecognitionListener(listener)
    }

    fun start() {
        sessionStartMs = SystemClock.elapsedRealtime()
        lastEndMs = 0L
        lastCumulativeText = ""

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        recognizer.startListening(intent)
    }

    fun stop() {
        runCatching { recognizer.stopListening() }
    }

    fun cancel() {
        runCatching { recognizer.cancel() }
    }

    fun destroy() {
        runCatching { recognizer.destroy() }
    }

    private fun errorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "录音错误，请检查麦克风"
        SpeechRecognizer.ERROR_CLIENT -> "语音识别客户端错误"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
        SpeechRecognizer.ERROR_NETWORK -> "网络不可用，系统语音识别需要联网或离线语音包"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别超时"
        SpeechRecognizer.ERROR_NO_MATCH -> "没有识别到歌词"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "语音识别服务忙，请稍后重试"
        SpeechRecognizer.ERROR_SERVER -> "语音识别服务错误"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有检测到语音"
        else -> "语音识别失败（$code）"
    }

    companion object {
        fun isAvailable(context: Context): Boolean =
            SpeechRecognizer.isRecognitionAvailable(context)
    }
}
