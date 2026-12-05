package com.samsung.health.mysteps.presentation

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.selects.select
import java.util.Locale
import java.util.UUID

/** Owned by a foreground screen. Audio is released before the following turn starts. */
class ConversationAudio(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private var transcript: CompletableDeferred<String>? = null
    private var tts: TextToSpeech? = null
    private val ready = CompletableDeferred<Boolean>()
    private var speaking: CompletableDeferred<Boolean>? = null

    suspend fun listen(): String {
        check(Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            "기기 내 음성 인식을 사용할 수 없어요. 한국어 음성 팩을 확인하거나 글로 대화해 주세요."
        }
        check(transcript == null) { "이미 듣고 있어요." }
        val speech = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        val result = CompletableDeferred<String>()
        recognizer = speech
        transcript = result
        try {
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onResults(data: Bundle) {
                    result.complete(data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                }
                override fun onError(error: Int) {
                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "목소리가 들리지 않아 통화를 잠시 멈췄어요. 다시 통화를 누르면 이어갈 수 있어요."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한을 허용해 주세요."
                        else -> "음성을 알아듣지 못했어요. 한국어 음성 인식 설정을 확인해 주세요."
                    }
                    result.completeExceptionally(IllegalStateException(message))
                }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            speech.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR"))
            return withTimeoutOrNull(65_000) { result.await() }.orEmpty()
        } finally {
            speech.cancel()
            speech.destroy()
            recognizer = null
            transcript = null
        }
    }

    suspend fun speak(text: String) {
        val finished = CompletableDeferred<Boolean>()
        val id = UUID.randomUUID().toString()
        speaking = finished
        try {
            if (tts == null) tts = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }
            val engine = checkNotNull(tts)
            val loaded = withTimeoutOrNull(8_000) {
                select { ready.onAwait { it }; finished.onAwait { false } }
            }
            if (finished.isCompleted) return
            check(loaded == true && engine.setLanguage(Locale.KOREAN) >= 0) {
                "한국어 음성을 재생할 수 없어요. 답변은 채팅에 남겼어요."
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id) finished.complete(true) }
                @Deprecated("Required by the platform")
                override fun onError(utteranceId: String?) { if (utteranceId == id) finished.complete(false) }
            })
            check(engine.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS &&
                withTimeoutOrNull(180_000) { finished.await() } == true) { "답변을 읽지 못했어요. 채팅에서 확인해 주세요." }
        } finally { tts?.stop(); speaking = null }
    }

    fun stopListening(cancel: Boolean) {
        if (cancel) { transcript?.complete(""); recognizer?.cancel() } else recognizer?.stopListening()
    }
    fun interruptSpeech() { speaking?.complete(true); tts?.stop() }
    fun stop() { stopListening(true); speaking?.complete(false); tts?.stop() }
    fun close() { stop(); tts?.shutdown(); tts = null }
}
