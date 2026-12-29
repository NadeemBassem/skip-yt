package com.nadeem.skip

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * بيفتح المايك ويسمّع. أي كلام يتقال = المستخدم صاحي.
 * في وضع «كلمة معينة» بنستنى كلمة من الكلمات المفتاحية بس.
 */
class VoiceWatcher(
    private val context: Context,
    private val keywordOnly: Boolean,
    private val onSpeech: (String) -> Unit
) : RecognitionListener {

    companion object {
        private val KEYWORDS = listOf(
            "صاحي", "لسه", "لسا", "لا", "لأ", "استنى", "استناني", "استني",
            "صحى", "وقفت", "بطل", "stop", "wait", "no", "awake"
        )
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var failures = 0
    private var gotResult = false

    fun start() {
        if (running) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onUnavailable?.invoke()
            return
        }
        running = true
        createRecognizer()
        main.postDelayed({ if (running) listenOnce() }, 150)
    }

    var onUnavailable: (() -> Unit)? = null

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun createRecognizer() {
        if (recognizer != null) return
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(this)
        }
    }

    private fun listenOnce() {
        if (!running) return
        createRecognizer()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 600)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleRestart(800)
        }
    }

    private fun scheduleRestart(delay: Long) {
        if (!running) return
        main.postDelayed({ if (running) listenOnce() }, delay)
    }

    private fun judge(text: String?) {
        if (text.isNullOrBlank()) return
        if (gotResult) return
        val clean = text.trim()
        if (clean.length < 2) return
        val hit = if (keywordOnly) {
            val norm = clean.lowercase()
            KEYWORDS.any { norm.contains(it) }
        } else {
            true
        }
        if (hit) {
            gotResult = true
            onSpeech(clean)
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        judge(list?.firstOrNull())
    }

    override fun onResults(results: Bundle?) {
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        judge(list?.firstOrNull())
        if (!gotResult) scheduleRestart(250)
    }

    override fun onError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                running = false
                onUnavailable?.invoke()
            }
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(900)
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                failures++
                if (failures > 6) onUnavailable?.invoke()
                scheduleRestart(300)
            }
            else -> {
                failures++
                if (failures > 4) onUnavailable?.invoke()
                scheduleRestart(700)
            }
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
