package com.personal.runtracker.location

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Small TextToSpeech wrapper for Nike Run Club / Strava-style audio cues
 * (lap splits, goal reached, auto-pause/resume, run finished).
 */
class RunAnnouncer(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayDeque<String>()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                runCatching {
                    val result = tts?.setLanguage(Locale.US)
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts?.language = Locale.getDefault()
                    }
                    tts?.setSpeechRate(1.02f)
                }
                ready = true
                while (pending.isNotEmpty()) {
                    speakNow(pending.removeFirst())
                }
            }
        }
    }

    fun announce(text: String) {
        if (text.isBlank()) return
        if (!ready) {
            pending.addLast(text)
            while (pending.size > 4) pending.removeFirst()
            return
        }
        speakNow(text)
    }

    private fun speakNow(text: String) {
        runCatching {
            tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "cue-${System.nanoTime()}")
        }
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
        pending.clear()
    }
}
