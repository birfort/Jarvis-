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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.app.voice.speechErrorText

@Composable
fun VoiceHost(
    session: Int,
    onPartial: (Int, String) -> Unit,
    onResult: (Int, String) -> Unit,
    onError: (Int, String) -> Unit,
    onListening: (Int, Boolean) -> Unit,
    onRms: (Int, Float) -> Unit = { _, _ -> },
    releaseOnStop: Boolean = false
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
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
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 300L)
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
        var released = false
        fun release() {
            if (released) return
            released = true
            delivered = true
            try {
                recognizer.cancel()
            } catch (_: Exception) {
            }
            val destroy = {
                try {
                    recognizer.destroy()
                } catch (_: Exception) {
                }
            }
            // на главном потоке уничтожаем сразу, до создания следующего: иначе ERROR_RECOGNIZER_BUSY
            if (Looper.myLooper() == Looper.getMainLooper()) destroy() else Handler(Looper.getMainLooper()).post { destroy() }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (releaseOnStop && event == Lifecycle.Event.ON_STOP) release()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            release()
        }
    }
}
