package com.personal.runtracker.location

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Small TextToSpeech wrapper for Nike Run Club / Strava-style audio cues
 * (lap splits, goal reached, auto-pause/resume, run finished).
 */
class RunAnnouncer(context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var released = false
    private val pending = ArrayDeque<String>()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            // Engine init can arrive off the main thread; marshal all state changes to main.
            mainHandler.post {
                if (released) return@post
                val engine = tts ?: return@post
                if (status == TextToSpeech.SUCCESS) {
                    runCatching {
                        val result = engine.setLanguage(Locale.US)
                        if (result == TextToSpeech.LANG_MISSING_DATA ||
                            result == TextToSpeech.LANG_NOT_SUPPORTED
                        ) {
                            engine.language = Locale.getDefault()
                        }
                        engine.setSpeechRate(1.02f)
                    }
                    ready = true
                    while (pending.isNotEmpty()) {
                        speakNow(engine, pending.removeFirst())
                    }
                }
            }
        }
    }

    fun announce(text: String) {
        if (text.isBlank() || released) return
        if (!ready) {
            pending.addLast(text)
            while (pending.size > 4) pending.removeFirst()
            return
        }
        speakNow(tts, text)
    }

    private fun speakNow(engine: TextToSpeech?, text: String) {
        runCatching {
            engine?.speak(text, TextToSpeech.QUEUE_ADD, null, "cue-${System.nanoTime()}")
        }
    }

    fun shutdown() {
        released = true
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
        pending.clear()
    }
}
