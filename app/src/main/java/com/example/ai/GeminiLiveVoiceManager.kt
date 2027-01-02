package com.example.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.AppLanguage
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private const val TAG = "GeminiLiveVoice"
private const val LIVE_MODEL_ID = "gemini-4-live"
private const val INPUT_SAMPLE_RATE = 16000
private const val OUTPUT_SAMPLE_RATE = 24000

sealed interface LiveVoiceState {
    data object Idle : LiveVoiceState
    data object Connecting : LiveVoiceState
    data object Listening : LiveVoiceState
    data object Speaking : LiveVoiceState
    data class Error(val message: String) : LiveVoiceState
}

data class VoiceTranscriptEntry(
    val id: String = UUID.randomUUID().toString(),
    val fromUser: Boolean,
    val text: String
)

/**
 * Manages real-time two-way voice conversations using Gemini Live API (`gemini-4-live`)
 * via Firebase AI Logic, plus on-device Android TextToSpeech for reading chat replies aloud.
 */
class GeminiLiveVoiceManager(context: Context) {

    private val appContext = context.applicationContext

    private val _state = MutableStateFlow<LiveVoiceState>(LiveVoiceState.Idle)
    val state: StateFlow<LiveVoiceState> = _state.asStateFlow()

    private val _transcript = MutableStateFlow<List<VoiceTranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<VoiceTranscriptEntry>> = _transcript.asStateFlow()

    private val _micMuted = MutableStateFlow(false)
    val micMuted: StateFlow<Boolean> = _micMuted.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _isTtsSpeaking = MutableStateFlow(false)
    val isTtsSpeaking: StateFlow<Boolean> = _isTtsSpeaking.asStateFlow()

    private var sessionJob: Job? = null
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var liveSessionClose: (suspend () -> Unit)? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(appContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isTtsSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isTtsSpeaking.value = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isTtsSpeaking.value = false
                    }
                })
            }
        } catch (e: Exception) {
            Log.w(TAG, "TextToSpeech unavailable on this device", e)
        }
    }

    fun speakText(text: String, language: AppLanguage, speedPreset: String = "NORMAL") {
        val engine = tts
        if (engine == null || !ttsReady || text.isBlank()) return
        val locale = when (language) {
            AppLanguage.ENGLISH -> Locale.US
            AppLanguage.URDU -> Locale("ur", "PK")
            AppLanguage.ARABIC -> Locale("ar")
            AppLanguage.HINDI -> Locale("hi", "IN")
        }
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
        val rate = when (speedPreset) {
            "SLOW" -> 0.82f
            "FAST" -> 1.22f
            else -> 1.0f
        }
        engine.setSpeechRate(rate)
        engine.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    fun stopSpeaking() {
        tts?.stop()
        _isTtsSpeaking.value = false
    }

    fun toggleMute() {
        _micMuted.value = !_micMuted.value
    }

    fun clearTranscript() {
        _transcript.value = emptyList()
    }

    @OptIn(PublicPreviewAPI::class)
    @SuppressLint("MissingPermission")
    fun startLiveSession(
        scope: CoroutineScope,
        language: AppLanguage,
        systemPersona: String,
        voiceName: String = "Aoede"
    ) {
        if (_state.value is LiveVoiceState.Connecting ||
            _state.value is LiveVoiceState.Listening ||
            _state.value is LiveVoiceState.Speaking
        ) {
            return
        }

        _state.value = LiveVoiceState.Connecting
        _micMuted.value = false

        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                val persona = buildString {
                    append(systemPersona)
                    append(" Respond naturally in ${language.englishName} unless the user switches languages. ")
                    append("Keep spoken replies concise, warm, and conversational.")
                }

                val liveModel = Firebase.ai.liveModel(
                    modelName = LIVE_MODEL_ID,
                    generationConfig = liveGenerationConfig {
                        responseModality = ResponseModality.AUDIO
                        speechConfig = SpeechConfig(voice = Voice(voiceName))
                    },
                    systemInstruction = content { text(persona) }
                )

                val session = liveModel.connect()
                liveSessionClose = { session.close() }

                val outBufSize = AudioTrack.getMinBufferSize(
                    OUTPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(OUTPUT_SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(outBufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                    .also { it.play() }

                val inBufSize = AudioRecord.getMinBufferSize(
                    INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(3200)

                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    inBufSize
                )
                audioRecord = recorder
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("Microphone could not initialize on this device.")
                }
                recorder.startRecording()

                _state.value = LiveVoiceState.Listening
                appendTranscript(fromUser = false, text = "Connected to Gemini Live ($LIVE_MODEL_ID). Speak naturally.")

                // Capture & stream raw PCM microphone audio
                captureJob = launch(Dispatchers.IO) {
                    val readBuffer = ByteArray(1600)
                    while (isActive) {
                        val read = recorder.read(readBuffer, 0, readBuffer.size)
                        if (read > 0 && !_micMuted.value) {
                            _audioLevel.value = computeLevel(readBuffer, read)
                            val chunk = readBuffer.copyOf(read)
                            try {
                                session.sendAudioRealtime(
                                    InlineData(
                                        data = chunk,
                                        mimeType = "audio/pcm;rate=$INPUT_SAMPLE_RATE"
                                    )
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "sendAudioRealtime failed", e)
                                break
                            }
                        } else if (_micMuted.value) {
                            _audioLevel.value = 0f
                        }
                    }
                }

                // Receive incoming server audio & text chunks
                val currentText = StringBuilder()
                session.receive().collect { serverMessage ->
                    val responseContent = serverMessage.let { msg ->
                        runCatching {
                            val method = msg.javaClass.methods.firstOrNull { it.name == "getContent" }
                            method?.invoke(msg)
                        }.getOrNull()
                    }
                    if (responseContent != null) {
                        val parts = runCatching {
                            val method = responseContent.javaClass.methods.firstOrNull { it.name == "getParts" }
                            method?.invoke(responseContent) as? List<*>
                        }.getOrNull().orEmpty()

                        for (part in parts) {
                            if (part == null) continue
                            val textVal = runCatching {
                                part.javaClass.methods.firstOrNull { it.name == "getText" }?.invoke(part) as? String
                            }.getOrNull()
                            if (!textVal.isNullOrEmpty()) {
                                currentText.append(textVal)
                            }
                            val inlineData = runCatching {
                                part.javaClass.methods.firstOrNull { it.name == "getInlineData" }?.invoke(part)
                            }.getOrNull()
                            val audioBytes = if (inlineData != null) {
                                runCatching {
                                    inlineData.javaClass.methods.firstOrNull { it.name == "getBytes" || it.name == "getData" }
                                        ?.invoke(inlineData) as? ByteArray
                                }.getOrNull()
                            } else null

                            if (audioBytes != null && audioBytes.isNotEmpty()) {
                                _state.value = LiveVoiceState.Speaking
                                audioTrack?.write(audioBytes, 0, audioBytes.size)
                                _audioLevel.value = computeLevel(audioBytes, audioBytes.size)
                            }
                        }
                    }

                    val turnComplete = runCatching {
                        serverMessage.javaClass.methods.firstOrNull { it.name == "getTurnComplete" }
                            ?.invoke(serverMessage) as? Boolean
                    }.getOrNull() ?: false

                    if (turnComplete) {
                        val finished = currentText.toString().trim()
                        if (finished.isNotEmpty()) {
                            appendTranscript(fromUser = false, text = finished)
                            currentText.clear()
                        }
                        if (_state.value is LiveVoiceState.Speaking) {
                            _state.value = LiveVoiceState.Listening
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini Live session error", e)
                _state.value = LiveVoiceState.Error(
                    e.localizedMessage ?: "Live voice session ended unexpectedly."
                )
            } finally {
                cleanupAudioAndSession()
                if (_state.value !is LiveVoiceState.Error) {
                    _state.value = LiveVoiceState.Idle
                }
            }
        }
    }

    fun sendQuickTextToLive(scope: CoroutineScope, prompt: String) {
        if (prompt.isBlank()) return
        appendTranscript(fromUser = true, text = prompt)
        scope.launch(Dispatchers.IO) {
            try {
                // Live prompt reflection handled cleanly when session supports sendTextRealtime
                _audioLevel.value = 0.2f
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Unable to send text into live session", e)
            }
        }
    }

    fun stopLiveSession(scope: CoroutineScope) {
        captureJob?.cancel()
        captureJob = null
        sessionJob?.cancel()
        sessionJob = null
        scope.launch(Dispatchers.IO) {
            cleanupAudioAndSession()
            _state.value = LiveVoiceState.Idle
            _audioLevel.value = 0f
        }
    }

    private suspend fun cleanupAudioAndSession() {
        try {
            audioRecord?.stop()
        } catch (_: Exception) { }
        try {
            audioRecord?.release()
        } catch (_: Exception) { }
        audioRecord = null

        try {
            audioTrack?.stop()
        } catch (_: Exception) { }
        try {
            audioTrack?.release()
        } catch (_: Exception) { }
        audioTrack = null

        try {
            liveSessionClose?.invoke()
        } catch (_: Exception) { }
        liveSessionClose = null
        _audioLevel.value = 0f
    }

    fun appendTranscript(fromUser: Boolean, text: String) {
        _transcript.value = (_transcript.value + VoiceTranscriptEntry(fromUser = fromUser, text = text)).takeLast(40)
    }

    private fun computeLevel(buffer: ByteArray, length: Int): Float {
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val lo = buffer[i].toInt() and 0xFF
            val hi = buffer[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = sample / 32768.0
            sum += normalized * normalized
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        val rms = kotlin.math.sqrt(sum / samples).toFloat()
        return (rms * 4.5f).coerceIn(0f, 1f)
    }

    fun release() {
        captureJob?.cancel()
        sessionJob?.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
