package com.example.stockshout

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale

class Speaker(context: Context) {
    private var ready = false
    private val waiting = mutableListOf<String>()
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts.language = Locale("en", "IN")
                // Alarm stream: audible even when media volume is low
                tts.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                synchronized(waiting) {
                    ready = true
                    waiting.forEach { play(it) }
                    waiting.clear()
                }
            }
        }
    }

    private fun play(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, System.nanoTime().toString())
    }

    fun say(text: String, times: Int = 3) = synchronized(waiting) {
        repeat(times) { if (ready) play(text) else waiting.add(text) }
    }

    fun close() = tts.shutdown()
}
