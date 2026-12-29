package com.vk.interiornotes.ui.common

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale

private const val NO_MATCH = "Didn't catch that. Tap Try again and start speaking right away, holding the phone a little closer."

/**
 * Speech-to-text for the mic buttons. Listens inside the app, showing the words as they are heard, so a miss can be
 * retried in place with a clear reason. Falls back to the system voice screen when no recogniser service is available.
 * Returns the function that starts listening; [onText] receives the recognised words.
 */
@Composable
fun rememberVoiceInput(prompt: String, onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val deliver by rememberUpdatedState(onText)
    var showDialog by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        else null
    }
    DisposableEffect(recognizer) { onDispose { recognizer?.destroy() } }

    val systemScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (res.resultCode == Activity.RESULT_OK && !spoken.isNullOrBlank()) deliver(spoken)
    }

    fun intent(withLanguage: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
        if (withLanguage) {
            val tag = speechLanguage()
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
        }
    }

    fun close() {
        recognizer?.cancel()
        listening = false
        showDialog = false
    }

    fun startListening(withLanguage: Boolean = true) {
        val r = recognizer
        if (r == null) {
            runCatching { systemScreen.launch(intent(withLanguage)) }.onFailure {
                Toast.makeText(context, "No speech service on this phone. Enable Google voice typing and try again.", Toast.LENGTH_LONG).show()
            }
            return
        }
        heard = ""
        error = null
        listening = true
        showDialog = true
        r.cancel()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { heard = it }
            }

            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    .orEmpty().ifBlank { heard.trim() }
                if (text.isNotBlank()) {
                    showDialog = false
                    deliver(text)
                } else {
                    error = NO_MATCH
                }
            }

            override fun onError(code: Int) {
                listening = false
                val partial = heard.trim()
                if (partial.isNotBlank() && (code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    showDialog = false
                    deliver(partial)
                    return
                }
                // 12 / 13: language not supported / not available (API 31+). Retry in the phone's default language.
                if (withLanguage && (code == 12 || code == 13)) {
                    startListening(withLanguage = false)
                    return
                }
                error = voiceErrorMessage(code)
            }
        })
        runCatching { r.startListening(intent(withLanguage)) }.onFailure {
            listening = false
            error = "Couldn't start the microphone. Try again."
        }
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening()
        else Toast.makeText(context, "Allow microphone access for Inteqo to use voice input", Toast.LENGTH_LONG).show()
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text(if (listening) "Listening…" else "Voice input") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (listening) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        error ?: heard.ifBlank { prompt },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = {
                if (listening) TextButton(onClick = { recognizer?.stopListening() }) { Text("Done") }
                else TextButton(onClick = { startListening() }) { Text("Try again") }
            },
            dismissButton = { TextButton(onClick = { close() }) { Text("Cancel") } },
        )
    }

    return {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted || recognizer == null) startListening() else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** Indian English for English phones (better with local accents and words like "loft", "pooja"); otherwise the phone's language. */
private fun speechLanguage(): String {
    val l = Locale.getDefault()
    return if (l.language == "en") "en-IN" else l.toLanguageTag()
}

private fun voiceErrorMessage(code: Int): String = when (code) {
    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NO_MATCH
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
        "Couldn't reach the speech service. Check the internet connection and try again."
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
        "Microphone permission is off. Turn it on in Settings > Apps > Inteqo > Permissions."
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The speech service is busy. Wait a second and try again."
    SpeechRecognizer.ERROR_AUDIO -> "The microphone couldn't be used. Close other apps using the mic and try again."
    else -> "Voice input stopped (code $code). Try again."
}
