package com.example.core.jarvis

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.domain.model.VoiceCapabilityStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Natural, honest Voice Jarvis bridge (TTS + Push-to-Talk STT):
 * - Lists installed Android TTS voices with quality (HIGH/NORMAL/ROBOTIC-FALLBACK) and OFFLINE/NETWORK tags.
 * - Speaks ONLY sanitized reply text in short sentence chunks with punctuation pauses & subtle prosody.
 * - Supports streaming sentence-by-sentence speech with instant interruption.
 * - Checks silent/DND mode and warns honestly instead of pretending audio played.
 * - Requests on-device STT only (zero INTERNET permission) with live partial transcripts & locale selector.
 * - Never runs always-listening / wake-word loops.
 */
class VoiceBridge(private val context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var banglaTtsAvailable = false
    private var recognizer: SpeechRecognizer? = null
    private var rawVoices: List<Voice> = emptyList()

    private var preferredVoiceEn: String = ""
    private var preferredVoiceBn: String = ""
    private var speechRate: Float = SpeechTextSanitizer.DEFAULT_SPEECH_RATE
    private var speechPitch: Float = SpeechTextSanitizer.DEFAULT_SPEECH_PITCH

    private val _ttsSpeaking = MutableStateFlow(false)
    val ttsSpeaking: StateFlow<Boolean> = _ttsSpeaking.asStateFlow()

    private val _sttListening = MutableStateFlow(false)
    val sttListening: StateFlow<Boolean> = _sttListening.asStateFlow()

    private val _sttPartialText = MutableStateFlow("")
    val sttPartialText: StateFlow<String> = _sttPartialText.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceInfo>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceInfo>> = _availableVoices.asStateFlow()

    private val _dndWarning = MutableStateFlow<String?>(null)
    val dndWarning: StateFlow<String?> = _dndWarning.asStateFlow()

    private val _ttsBanglaAvailable = MutableStateFlow(false)
    val ttsBanglaAvailable: StateFlow<Boolean> = _ttsBanglaAvailable.asStateFlow()

    private var streamUtteranceCounter = 0

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext, this)
        }
        refreshDndStatus()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            val engine = tts
            if (engine != null) {
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _ttsSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId?.endsWith("_end") == true || utteranceId == "ghost_audition") {
                            _ttsSpeaking.value = false
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _ttsSpeaking.value = false
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _ttsSpeaking.value = false
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _ttsSpeaking.value = false
                    }
                })
                refreshInstalledVoices(engine)
            }
            val resBn = engine?.isLanguageAvailable(Locale.forLanguageTag("bn-BD")) ?: TextToSpeech.LANG_MISSING_DATA
            val resIn = engine?.isLanguageAvailable(Locale.forLanguageTag("bn-IN")) ?: TextToSpeech.LANG_MISSING_DATA
            banglaTtsAvailable = resBn >= TextToSpeech.LANG_AVAILABLE ||
                resIn >= TextToSpeech.LANG_AVAILABLE ||
                _availableVoices.value.any { it.localeTag.startsWith("bn", ignoreCase = true) }
            _ttsBanglaAvailable.value = banglaTtsAvailable
            applyVoiceForLanguage(isBangla = false)
        } else {
            ttsReady = false
            _ttsBanglaAvailable.value = false
        }
    }

    private fun refreshInstalledVoices(engine: TextToSpeech) {
        val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        rawVoices = voices
        val infoList = voices
            .filter { v ->
                val lang = v.locale?.language?.lowercase(Locale.US).orEmpty()
                lang == "en" || lang == "bn"
            }
            .map { v ->
                val isNet = v.isNetworkConnectionRequired
                val (qLabel, qScore) = SpeechTextSanitizer.classifyVoiceQuality(
                    voiceName = v.name,
                    androidQuality = v.quality,
                    isNetworkRequired = isNet,
                )
                val tag = v.locale.toLanguageTag()
                val disp = when {
                    tag.equals("bn-BD", true) -> "বাংলা (BD)"
                    tag.equals("bn-IN", true) -> "বাংলা (IN)"
                    else -> v.locale.getDisplayName(Locale.US).ifBlank { tag }
                }
                TtsVoiceInfo(
                    name = v.name,
                    localeTag = tag,
                    displayLanguage = disp,
                    isNetworkRequired = isNet,
                    qualityLabel = qLabel,
                    qualityScore = qScore,
                    genderLabel = SpeechTextSanitizer.classifyVoiceGender(v.name),
                )
            }
            .sortedWith(
                compareByDescending<TtsVoiceInfo> { !it.isNetworkRequired }
                    .thenByDescending { it.genderLabel == "MALE" }
                    .thenByDescending { it.localeTag.equals("en-GB", ignoreCase = true) }
                    .thenByDescending { it.qualityScore }
                    .thenBy { it.localeTag }
                    .thenBy { it.name }
            )
        _availableVoices.value = infoList
    }

    fun applyVoiceConfig(
        voiceEn: String,
        voiceBn: String,
        rate: Float,
        pitch: Float,
    ) {
        preferredVoiceEn = voiceEn
        preferredVoiceBn = voiceBn
        speechRate = rate.coerceIn(0.65f, 1.45f)
        speechPitch = pitch.coerceIn(0.75f, 1.35f)
        tts?.setSpeechRate(speechRate)
        tts?.setPitch(speechPitch)
    }

    fun refreshDndStatus(): String? {
        val note = runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val ringer = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
            val mediaVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 1
            val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
            when {
                filter == NotificationManager.INTERRUPTION_FILTER_NONE -> "Do Not Disturb (Total Silence) is ON — voice output may be muted by Android."
                filter == NotificationManager.INTERRUPTION_FILTER_ALARMS -> "Do Not Disturb (Alarms only) is ON — voice may be suppressed."
                mediaVol == 0 -> "Media volume is 0 — raise volume to hear Jarvis."
                ringer == AudioManager.RINGER_MODE_SILENT -> "Phone is in Silent mode (check media volume to hear voice)."
                else -> null
            }
        }.getOrNull()
        _dndWarning.value = note
        return note
    }

    fun getStatus(): VoiceCapabilityStatus {
        val dnd = refreshDndStatus()
        val onDeviceStt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        } else {
            false
        }
        val sttShort = if (onDeviceStt) "ON-DEVICE" else "NETWORK-REQUIRED / UNAVAILABLE"
        val sttLabel = if (onDeviceStt) {
            "ON-DEVICE STT reported available (Push-to-Talk, zero INTERNET)"
        } else {
            "Offline STT unavailable on this OS/device — network STT blocked (zero INTERNET permission)."
        }
        val ttsLabel = when {
            !ttsReady -> "TTS unavailable"
            banglaTtsAvailable -> "TTS ready (English + Bangla voice reported · ${_availableVoices.value.size} voices)"
            else -> "TTS ready (English only — Bangla voice missing on device)"
        }
        val bnNotice = when {
            !ttsReady -> "TTS engine not ready yet."
            banglaTtsAvailable -> ""
            else -> "Bangla (bn-BD) voice is missing. Tap OPEN SYSTEM TTS SETTINGS to download Google Speech Services Bangla & high-quality English voices."
        }
        return VoiceCapabilityStatus(
            onDeviceSttAvailable = onDeviceStt,
            sttLabel = sttLabel,
            ttsReady = ttsReady,
            ttsBanglaAvailable = banglaTtsAvailable,
            ttsLabel = ttsLabel,
            dndNote = dnd.orEmpty(),
            sttLabelShort = sttShort,
            banglaVoiceNotice = bnNotice,
        )
    }

    private fun applyVoiceForLanguage(isBangla: Boolean) {
        val engine = tts ?: return
        val wantedName = if (isBangla) preferredVoiceBn else preferredVoiceEn
        val selectedVoice = if (wantedName.isNotBlank()) {
            rawVoices.firstOrNull { it.name == wantedName }
        } else {
            val langPrefix = if (isBangla) "bn" else "en"
            // Prefer: OFFLINE -> MALE -> en-GB (for Jarvis) -> HIGH quality
            rawVoices
                .filter { it.locale?.language?.equals(langPrefix, ignoreCase = true) == true }
                .sortedWith(
                    compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                        .thenByDescending { SpeechTextSanitizer.classifyVoiceGender(it.name) == "MALE" }
                        .thenByDescending { !isBangla && it.locale?.toLanguageTag().equals("en-GB", ignoreCase = true) }
                        .thenByDescending { v ->
                            SpeechTextSanitizer.classifyVoiceQuality(v.name, v.quality, v.isNetworkConnectionRequired).second
                        }
                        .thenByDescending { it.quality }
                )
                .firstOrNull()
        }
        if (selectedVoice != null) {
            runCatching { engine.voice = selectedVoice }
        } else if (isBangla && banglaTtsAvailable) {
            runCatching { engine.language = Locale.forLanguageTag("bn-BD") }
        } else {
            runCatching { engine.language = Locale.UK }
        }
        engine.setSpeechRate(speechRate)
        engine.setPitch(speechPitch)
    }

    /**
     * Speaks sanitized reply text sentence-by-sentence with natural punctuation pauses
     * and subtle prosody shifts so replies sound calmer and less robotic.
     */
    fun speak(
        text: String,
        muted: Boolean,
        language: String = "en",
        summarizeIfLong: Boolean = true,
    ) {
        if (muted || !ttsReady || text.isBlank()) return
        refreshDndStatus()
        val engine = tts ?: return
        val clean = SpeechTextSanitizer.sanitizeForSpeech(
            rawText = text,
            language = language,
            summarizeIfLong = summarizeIfLong,
        )
        if (clean.isBlank()) return

        // Split mixed Bangla + English runs so Bengali script never goes silently to English phonemes
        val runs = SpeechTextSanitizer.splitByScript(clean)
            .filter { (_, isBn) -> !isBn || banglaTtsAvailable }
        if (runs.isEmpty()) return

        val baseId = "ghost_${++streamUtteranceCounter}"
        _ttsSpeaking.value = true
        var uttIdx = 0
        runs.forEachIndexed { runIdx, (runText, isBnRun) ->
            val sentences = SpeechTextSanitizer.splitIntoSentences(runText).ifEmpty { listOf(runText) }
            sentences.forEachIndexed { sIdx, sentence ->
                applyVoiceForLanguage(isBangla = isBnRun)
                val mode = if (uttIdx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val pitchOffset = when {
                    sentence.endsWith("?") -> 0.03f
                    uttIdx % 2 == 1 -> -0.02f
                    else -> 0f
                }
                engine.setPitch((speechPitch + pitchOffset).coerceIn(0.75f, 1.35f))
                val isLast = runIdx == runs.lastIndex && sIdx == sentences.lastIndex
                val uttId = if (isLast) "${baseId}_${uttIdx}_end" else "${baseId}_$uttIdx"
                engine.speak(sentence, mode, null, uttId)
                if (!isLast) {
                    engine.playSilentUtterance(170L, TextToSpeech.QUEUE_ADD, "${baseId}_pause_$uttIdx")
                }
                uttIdx++
            }
        }
    }

    /**
     * Speaks a completed streaming sentence chunk without interrupting earlier queued chunks.
     */
    fun speakStreamingSentence(
        sentence: String,
        muted: Boolean,
        language: String = "en",
        isFirstChunk: Boolean = false,
        isFinalChunk: Boolean = false,
    ) {
        if (muted || !ttsReady || sentence.isBlank()) return
        val clean = SpeechTextSanitizer.sanitizeForSpeech(
            rawText = sentence,
            language = language,
            summarizeIfLong = false,
        )
        if (clean.isBlank()) return
        val engine = tts ?: return
        if (isFirstChunk) {
            refreshDndStatus()
            val isBangla = SpeechTextSanitizer.isBanglaText(clean) || language == "bn"
            applyVoiceForLanguage(isBangla = isBangla && banglaTtsAvailable)
        }
        val mode = if (isFirstChunk) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val pitchOffset = if (clean.endsWith("?")) 0.04f else 0f
        engine.setPitch((speechPitch + pitchOffset).coerceIn(0.75f, 1.35f))
        val id = if (isFinalChunk) "ghost_stream_${++streamUtteranceCounter}_end" else "ghost_stream_${++streamUtteranceCounter}"
        _ttsSpeaking.value = true
        engine.speak(clean, mode, null, id)
        if (!isFinalChunk) {
            engine.playSilentUtterance(160L, TextToSpeech.QUEUE_ADD, "ghost_stream_pause_$streamUtteranceCounter")
        }
    }

    fun auditionVoice(voiceName: String, sampleLang: String): String? {
        if (!ttsReady) return "TTS engine is not ready."
        refreshDndStatus()
        val engine = tts ?: return "TTS unavailable."
        val target = rawVoices.firstOrNull { it.name == voiceName }
            ?: return "Voice not found on device."
        runCatching { engine.voice = target }.onFailure { return "Failed to select voice: ${it.message}" }
        engine.setSpeechRate(speechRate)
        engine.setPitch(speechPitch)
        val sample = if (sampleLang == "bn") {
            SpeechTextSanitizer.JARVIS_AUDITION_BN
        } else {
            SpeechTextSanitizer.JARVIS_AUDITION_EN
        }
        _ttsSpeaking.value = true
        engine.speak(sample, TextToSpeech.QUEUE_FLUSH, null, "ghost_audition")
        return _dndWarning.value
    }

    fun openSystemTtsSettings(): Boolean {
        return runCatching {
            val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        _ttsSpeaking.value = false
    }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
        _sttListening.value = false
    }

    fun startPushToTalk(
        localeMode: String = "auto",
        onPartial: (String) -> Unit = {},
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        stopSpeaking()
        val onDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        if (!onDevice) {
            _sttListening.value = false
            onError("On-device offline SpeechRecognizer is unavailable on this device. This app has zero INTERNET permission so cloud STT cannot run. Type your command instead.")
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
            _sttPartialText.value = ""
            _sttListening.value = true
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _sttListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _sttListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    _sttListening.value = false
                }

                override fun onError(error: Int) {
                    _sttListening.value = false
                    _sttPartialText.value = ""
                    onError("On-device STT error code=$error (no network used).")
                }

                override fun onResults(results: Bundle?) {
                    _sttListening.value = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val top = matches?.firstOrNull()?.trim()
                    _sttPartialText.value = ""
                    if (!top.isNullOrBlank()) onResult(top) else onError("No speech recognized.")
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _sttPartialText.value = partial
                        onPartial(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                when (localeMode) {
                    "en-US", "bn-BD" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeMode)
                }
            }
            sr.startListening(intent)
        }.onFailure {
            _sttListening.value = false
            _sttPartialText.value = ""
            onError("Failed to start on-device STT: ${it.message}")
        }
    }

    fun release() {
        runCatching { recognizer?.destroy() }
        recognizer = null
        _sttListening.value = false
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        _ttsSpeaking.value = false
    }
}
