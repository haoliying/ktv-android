package com.singlab.ktv.lyric

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var active = false
    private var sessionStartMs = 0L
    private var lastEndMs = 0L
    private var lastCumulativeText = ""

    private val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        // 缩短静音判定，避免一句唱完迟迟不结算
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            // 一句结束，稍后重启下一轮连续识别
            scheduleRestart()
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotBlank()) {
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
            scheduleRestart()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotBlank()) onPartial(text)
        }

        override fun onError(error: Int) {
            if (active) {
                // 常见无匹配/超时不算致命错误，继续下一轮；其他错误提示后也尝试继续
                if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                    error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT &&
                    error != SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                ) {
                    onError(errorMessage(error))
                }
                scheduleRestart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 600L else 200L)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    init {
        recognizer.setRecognitionListener(listener)
    }

    /** 关键：识别结束/出错后自动重开，实现“一边播放一边持续听写”。 */
    private fun scheduleRestart(delayMs: Long = 200L) {
        if (!active) return
        handler.postDelayed({
            if (active) {
                runCatching { recognizer.startListening(intent) }
                    .onFailure { scheduleRestart(500L) }
            }
        }, delayMs)
    }

    fun start() {
        active = true
        sessionStartMs = SystemClock.elapsedRealtime()
        lastEndMs = 0L
        lastCumulativeText = ""
        runCatching { recognizer.startListening(intent) }
            .onFailure { onError("语音识别启动失败：${it.message ?: "未知错误"}") }
    }

    fun stop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer.stopListening() }
    }

    fun cancel() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer.cancel() }
    }

    fun destroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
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
