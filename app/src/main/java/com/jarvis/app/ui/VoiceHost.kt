package com.jarvis.app.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.jarvis.app.voice.speechErrorText

@Composable
fun VoiceHost(
    session: Int,
    onPartial: (Int, String) -> Unit,
    onResult: (Int, String) -> Unit,
    onError: (Int, String) -> Unit,
    onListening: (Int, Boolean) -> Unit,
    onRms: (Int, Float) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    DisposableEffect(session) {
        if (session <= 0) {
            return@DisposableEffect onDispose { }
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(session, "Распознавание речи недоступно на этом устройстве.")
            return@DisposableEffect onDispose { }
        }
        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            onError(session, "Не удалось запустить распознавание: ${e.message ?: "ошибка"}")
            return@DisposableEffect onDispose { }
        }
        var delivered = false
        fun deliver(block: () -> Unit) {
            if (delivered) return
            delivered = true
            block()
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListening(session, true)
            override fun onBeginningOfSpeech() = onListening(session, true)
            override fun onRmsChanged(rmsdB: Float) = onRms(session, rmsdB)
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = onListening(session, false)
            override fun onError(error: Int) {
                deliver { onError(session, speechErrorText(error)) }
            }
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                deliver {
                    if (text.isBlank()) onError(session, "Речь не распознана. Повторите.")
                    else onResult(session, text)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (text.isNotBlank() && !delivered) onPartial(session, text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            onListening(session, true)
            recognizer.startListening(intent)
        } catch (e: Exception) {
            deliver { onError(session, "Не удалось начать прослушивание: ${e.message ?: "ошибка"}") }
        }
        onDispose {
            try {
                recognizer.cancel()
            } catch (_: Exception) {
            }
            Handler(Looper.getMainLooper()).post {
                try {
                    recognizer.destroy()
                } catch (_: Exception) {
                }
            }
        }
    }
}
