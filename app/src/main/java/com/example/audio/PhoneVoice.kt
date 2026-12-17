package com.example.audio

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * The phone's own Arabic text-to-speech, used for the standings when ElevenLabs cannot
 * make the clip (for example when the monthly credits are used up). Free and offline.
 */
object PhoneVoice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null
    private val callbacks = mutableMapOf<String, () -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** Speaks [text]; [onDone] runs on the main thread with true when it was spoken. */
    fun speak(context: Context, text: String, volume: Float = 1f, onDone: (Boolean) -> Unit) {
        val job = {
            val engine = tts
            if (engine == null || !ready) {
                onDone(false)
            } else {
                val id = "okey_${System.nanoTime()}"
                callbacks[id] = { onDone(true) }
                val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f)) }
                if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) {
                    callbacks.remove(id)
                    onDone(false)
                }
            }
        }
        if (tts != null) {
            if (ready) job() else pending = job
            return
        }
        pending = job
        tts = TextToSpeech(context.applicationContext) { status ->
            val engine = tts
            ready = status == TextToSpeech.SUCCESS && engine != null && pickArabic(engine)
            if (ready) engine?.setOnUtteranceProgressListener(listener)
            if (!ready) { engine?.shutdown(); tts = null }
            val run = pending
            pending = null
            main.post { run?.invoke() }
        }
    }

    fun stop() { tts?.stop() }

    private fun pickArabic(engine: TextToSpeech): Boolean {
        val choices = listOf(Locale("ar", "SA"), Locale("ar", "AE"), Locale("ar"))
        for (locale in choices) {
            val result = engine.setLanguage(locale)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setSpeechRate(0.95f)
                return true
            }
        }
        return false
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) = finish(utteranceId)
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = finish(utteranceId)
        override fun onStop(utteranceId: String?, interrupted: Boolean) = finish(utteranceId)
        private fun finish(id: String?) {
            val done = id?.let { callbacks.remove(it) } ?: return
            main.post { done() }
        }
    }
}
