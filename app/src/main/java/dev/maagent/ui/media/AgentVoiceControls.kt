package dev.maagent.ui.media

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import dev.maagent.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private enum class VoicePhase { IDLE, LISTENING, SPEAKING }
private enum class VoiceMessage { DICTATION_UNAVAILABLE, MIC_DENIED, DICTATION_FAILED, NO_VOICE, SPEAK_FAILED }

/**
 * Optional user-triggered voice input for a draft. The read-aloud target must be an
 * app-generated, non-sensitive status; do not pass raw commands, OCR, or file text.
 */
@Composable
fun AgentVoiceControls(
    enabled: Boolean,
    speechText: String?,
    observedDraft: String? = null,
    readDraft: (() -> String)? = null,
    onTranscript: (String) -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val allowed by rememberUpdatedState(enabled)
    val draftInput by rememberUpdatedState(onTranscript)
    val session = remember(context.applicationContext) { VoiceSession(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var asksForMic by remember { mutableStateOf(false) }
    val readable = MediaPolicy.speakableStatus(speechText)
    val canDictate = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        }.getOrDefault(false) else false
    }

    fun startDictation() {
        if (!allowed || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val sourceDraft = readDraft?.invoke() ?: observedDraft
        session.listen(locale) { transcript ->
            if (allowed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                (readDraft?.invoke() ?: observedDraft) == sourceDraft) {
                draftInput(transcript)
            }
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch { withTimeoutOrNull(5000L) { lifecycle.withResumed { startDictation() } } }
        } else if (allowed) session.micDenied()
    }

    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && session.phase != VoicePhase.IDLE) session.reset()
            if (event == Lifecycle.Event.ON_STOP) asksForMic = false
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            session.reset()
        }
    }
    LaunchedEffect(enabled) {
        if (!enabled) {
            asksForMic = false
            session.reset()
        }
    }
    LaunchedEffect(observedDraft) {
        if (session.phase == VoicePhase.LISTENING) session.reset()
    }
    LaunchedEffect(session.phase) {
        when (session.phase) {
            VoicePhase.LISTENING -> { delay(20_000L); session.timeout() }
            VoicePhase.SPEAKING -> { delay(30_000L); session.timeout() }
            VoicePhase.IDLE -> Unit
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (canDictate) {
            OutlinedButton(onClick = {
                if (session.phase == VoicePhase.LISTENING) session.reset()
                else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startDictation()
                } else asksForMic = true
            }, enabled = enabled && session.phase != VoicePhase.SPEAKING, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (session.phase == VoicePhase.LISTENING)
                    R.string.media_cancel_dictation else R.string.media_dictate))
            }
            if (session.phase == VoicePhase.LISTENING) {
                Text(stringResource(R.string.media_listening), style = MaterialTheme.typography.labelMedium)
            }
        } else {
            Text(stringResource(R.string.media_dictation_unavailable), style = MaterialTheme.typography.labelMedium)
        }
        if (readable != null || session.phase == VoicePhase.SPEAKING) {
            TextButton(onClick = {
                if (session.phase == VoicePhase.SPEAKING) session.reset()
                else if (readable != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    session.speak(readable, locale)
                }
            }, enabled = enabled && session.phase != VoicePhase.LISTENING) {
                Text(stringResource(if (session.phase == VoicePhase.SPEAKING)
                    R.string.media_stop_speaking else R.string.media_read_status))
            }
        }
        session.message?.let { message ->
            Text(stringResource(when (message) {
                VoiceMessage.DICTATION_UNAVAILABLE -> R.string.media_dictation_unavailable
                VoiceMessage.MIC_DENIED -> R.string.media_mic_denied
                VoiceMessage.DICTATION_FAILED -> R.string.media_dictation_failed
                VoiceMessage.NO_VOICE -> R.string.media_no_offline_voice
                VoiceMessage.SPEAK_FAILED -> R.string.media_speak_failed
            }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
    if (asksForMic && enabled) {
        AlertDialog(onDismissRequest = { asksForMic = false },
            title = { Text(stringResource(R.string.media_mic_title)) },
            text = { Text(stringResource(R.string.media_mic_explanation)) },
            confirmButton = {
                TextButton(onClick = {
                    asksForMic = false
                    runCatching { microphone.launch(Manifest.permission.RECORD_AUDIO) }
                        .onFailure { session.micDenied() }
                }) { Text(stringResource(R.string.media_mic_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { asksForMic = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private class VoiceSession(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var synthesis: TextToSpeech? = null
    private var sequence = 0L
    var phase by mutableStateOf(VoicePhase.IDLE)
        private set
    var message by mutableStateOf<VoiceMessage?>(null)
        private set

    fun reset(failure: VoiceMessage? = null) {
        ++sequence // Invalidate callbacks even if an Android service responds after teardown.
        phase = VoicePhase.IDLE
        message = failure
        val mic = recognizer
        recognizer = null
        runCatching { mic?.cancel() }
        runCatching { mic?.destroy() }
        val speaker = synthesis
        synthesis = null
        runCatching { speaker?.stop() }
        runCatching { speaker?.shutdown() }
    }

    fun micDenied() = reset(VoiceMessage.MIC_DENIED)

    fun timeout() {
        when (phase) {
            VoicePhase.LISTENING -> reset(VoiceMessage.DICTATION_FAILED)
            VoicePhase.SPEAKING -> reset(VoiceMessage.SPEAK_FAILED)
            VoicePhase.IDLE -> Unit
        }
    }

    fun listen(locale: Locale, onText: (String) -> Unit) {
        reset()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            reset(VoiceMessage.DICTATION_UNAVAILABLE)
            return
        }
        listenOnDevice(locale, onText)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun listenOnDevice(locale: Locale, onText: (String) -> Unit) {
        val id = sequence
        try {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                reset(VoiceMessage.DICTATION_UNAVAILABLE)
                return
            }
            val mic = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer = mic
            mic.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onError(error: Int) {
                    if (id == sequence) reset(
                        when (error) {
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                            SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> VoiceMessage.DICTATION_UNAVAILABLE
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceMessage.MIC_DENIED
                            else -> VoiceMessage.DICTATION_FAILED
                        }
                    )
                }
                override fun onResults(results: Bundle?) {
                    if (id != sequence) return
                    val text = MediaPolicy.editableTranscript(
                        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    )
                    reset(if (text == null) VoiceMessage.DICTATION_FAILED else null)
                    text?.let(onText)
                }
            })
            phase = VoicePhase.LISTENING
            mic.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            })
        } catch (_: SecurityException) {
            reset(VoiceMessage.MIC_DENIED)
        } catch (_: RuntimeException) {
            reset(VoiceMessage.DICTATION_UNAVAILABLE)
        }
    }

    fun speak(text: String, locale: Locale) {
        reset()
        val id = sequence
        phase = VoicePhase.SPEAKING
        try {
            synthesis = TextToSpeech(context) { status ->
                main.post {
                    if (id == sequence) {
                        if (status == TextToSpeech.SUCCESS) speakInitialized(text, locale, id)
                        else reset(VoiceMessage.NO_VOICE)
                    }
                }
            }
        } catch (_: RuntimeException) {
            reset(VoiceMessage.SPEAK_FAILED)
        }
    }

    private fun speakInitialized(text: String, locale: Locale, id: Long) {
        val speaker = synthesis ?: run {
            reset(VoiceMessage.NO_VOICE)
            return
        }
        try {
            val voice = speaker.voices.orEmpty().asSequence().filter {
                !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() &&
                    MediaPolicy.voiceLocaleScore(locale, it.locale) > 0
            }.maxWithOrNull(compareBy({ MediaPolicy.voiceLocaleScore(locale, it.locale) }, { it.quality }))
            if (voice == null || speaker.setVoice(voice) != TextToSpeech.SUCCESS || speaker.voice != voice) {
                reset(VoiceMessage.NO_VOICE)
                return
            }
            val utterance = "ma-agent-status-$id"
            val listener = speaker.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = finish(utteranceId, null)
                @Deprecated("Required pre-API-21 interface")
                override fun onError(utteranceId: String?) = finish(utteranceId, VoiceMessage.SPEAK_FAILED)
                override fun onError(utteranceId: String?, errorCode: Int) =
                    finish(utteranceId, VoiceMessage.SPEAK_FAILED)
                override fun onStop(utteranceId: String?, interrupted: Boolean) = finish(utteranceId, null)
                private fun finish(utteranceId: String?, failure: VoiceMessage?) {
                    if (utteranceId == utterance) main.post { if (id == sequence) reset(failure) }
                }
            })
            if (listener != TextToSpeech.SUCCESS ||
                speaker.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utterance) != TextToSpeech.SUCCESS) {
                reset(VoiceMessage.SPEAK_FAILED)
            }
        } catch (_: RuntimeException) {
            reset(VoiceMessage.SPEAK_FAILED)
        }
    }
}
