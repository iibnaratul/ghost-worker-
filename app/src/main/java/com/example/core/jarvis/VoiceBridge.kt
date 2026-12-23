package com.example.core.jarvis

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.example.domain.model.VoiceCapabilityStatus
import java.util.Locale

/**
 * Honest Phase 2 Push-to-Talk + TTS helper.
 * - Never claims offline STT unless Android reports on-device recognition available.
 * - Never runs always-listening / wake-word loops (battery + privacy).
 * - Reports Bangla TTS availability truthfully.
 */
class VoiceBridge(private val context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var banglaTtsAvailable = false
    private var recognizer: SpeechRecognizer? = null

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext, this)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            val resBn = tts?.isLanguageAvailable(Locale.forLanguageTag("bn-BD")) ?: TextToSpeech.LANG_MISSING_DATA
            val resIn = tts?.isLanguageAvailable(Locale.forLanguageTag("bn-IN")) ?: TextToSpeech.LANG_MISSING_DATA
            banglaTtsAvailable = resBn >= TextToSpeech.LANG_AVAILABLE || resIn >= TextToSpeech.LANG_AVAILABLE
            tts?.language = Locale.US
        } else {
            ttsReady = false
        }
    }

    fun getStatus(): VoiceCapabilityStatus {
        val onDeviceStt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        } else {
            false
        }
        val sttLabel = if (onDeviceStt) {
            "On-device STT reported available (Push-to-Talk)"
        } else {
            "Offline STT unavailable on this OS/device — Android recognizer may need network (optional, OFF by default)"
        }
        val ttsLabel = when {
            !ttsReady -> "TTS unavailable"
            banglaTtsAvailable -> "TTS ready (English + Bangla voice reported)"
            else -> "TTS ready (English; Bangla voice missing — quality limited)"
        }
        return VoiceCapabilityStatus(
            onDeviceSttAvailable = onDeviceStt,
            sttLabel = sttLabel,
            ttsReady = ttsReady,
            ttsBanglaAvailable = banglaTtsAvailable,
            ttsLabel = ttsLabel,
        )
    }

    fun speak(text: String, muted: Boolean) {
        if (muted || !ttsReady || text.isBlank()) return
        val isBangla = text.any { it in '\u0980'..'\u09FF' }
        val engine = tts ?: return
        if (isBangla && banglaTtsAvailable) {
            engine.language = Locale.forLanguageTag("bn-BD")
        } else {
            engine.language = Locale.US
        }
        engine.speak(text.take(400), TextToSpeech.QUEUE_FLUSH, null, "ghost_jarvis_tts")
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
    }

    fun startPushToTalk(
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val onDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        if (!onDevice) {
            onError("On-device offline SpeechRecognizer is unavailable. App has zero INTERNET permission so cloud STT cannot run. Type your command instead.")
            return
        }
        runCatching {
            recognizer?.destroy()
            val sr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) {
                    onError("On-device STT error code=$error (no network used).")
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val top = matches?.firstOrNull()?.trim()
                    if (!top.isNullOrBlank()) onResult(top) else onError("No speech recognized.")
                }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            sr.startListening(intent)
        }.onFailure {
            onError("Failed to start on-device STT: ${it.message}")
        }
    }

    fun release() {
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
    }
}
