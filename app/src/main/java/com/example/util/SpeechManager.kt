package com.example.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

class SpeechManager(private val context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isTtsReady = false

    init {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (e: Exception) {
            Log.e("SpeechManager", "Error initializing TTS: ${e.message}")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.US)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w("SpeechManager", "US English language not supported or missing data")
            } else {
                isTtsReady = true
                tts?.setSpeechRate(0.95f)
                tts?.setPitch(1.05f)
            }
        } else {
            Log.e("SpeechManager", "TTS initialization failed with status $status")
        }
    }

    fun playToneAndVibrate() {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 300)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 150, 100, 250), -1)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 150, 100, 250), -1)
            }
        } catch (e: Exception) {
            Log.e("SpeechManager", "Error playing tone/vibration: ${e.message}")
        }
    }

    fun announceDone(ticketNumberFormatted: String? = null, customerName: String? = null) {
        playToneAndVibrate()

        val textToSpeak = if (ticketNumberFormatted != null && customerName != null) {
            "It's done bro! $ticketNumberFormatted for $customerName is ready."
        } else if (ticketNumberFormatted != null) {
            "It's done bro! $ticketNumberFormatted, you are up!"
        } else {
            "It's done bro!"
        }

        if (isTtsReady && tts != null) {
            tts?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, "QueueMeAlert")
        }
    }

    fun speak(text: String) {
        playToneAndVibrate()
        if (isTtsReady && tts != null) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "QueueMeAlert")
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            Log.e("SpeechManager", "Error shutting down TTS: ${e.message}")
        }
    }
}
