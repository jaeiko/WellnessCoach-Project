package com.samsung.health.mysteps.domain

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class VoicePhase(val description: String) {
    LISTENING("듣고 있어요"), WAITING("답변을 기다리고 있어요"), SPEAKING("먼저봄이 말하고 있어요")
}

suspend fun voiceConversation(listen: suspend () -> String, reply: suspend (String) -> String?,
    speak: suspend (String) -> Unit, phase: (VoicePhase) -> Unit) {
    while (true) {
        currentCoroutineContext().ensureActive()
        phase(VoicePhase.LISTENING)
        val text = listen().trim()
        if (text.isEmpty() || text.trimEnd('.', '!') in setOf("통화 종료", "통화 끝", "전화 끊어", "통화 그만")) return
        phase(VoicePhase.WAITING)
        val answer = reply(text) ?: error("답변을 받지 못했어요. 채팅에서 다시 보낼 수 있어요.")
        currentCoroutineContext().ensureActive()
        phase(VoicePhase.SPEAKING)
        speak(answer)
    }
}
