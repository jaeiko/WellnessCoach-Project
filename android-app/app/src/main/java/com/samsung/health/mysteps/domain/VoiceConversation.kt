package com.samsung.health.mysteps.domain

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class VoicePhase(val description: String) {
    LISTENING("듣고 있어요"), WAITING("답변을 기다리고 있어요"), SPEAKING("웰코가 말하고 있어요")
}

private val hangup = Regex("""(?:이제\s*)?(?:(?:통화|전화)(?:를)?\s*)?(?:끊어(?:줘|주세요)?|끊자|끊을게(?:요)?|(?:통화|전화)\s*(?:종료|끝|그만)|(?:통화|전화)\s*마칠게(?:요)?)[.!?…]*""")

fun isVoiceHangup(text: String) = hangup.matches(withoutCallName(text))

suspend fun voiceConversation(listen: suspend () -> String, reply: suspend (String) -> String?,
    speak: suspend (String) -> Unit, phase: (VoicePhase) -> Unit) {
    while (true) {
        currentCoroutineContext().ensureActive()
        phase(VoicePhase.LISTENING)
        val text = listen().trim()
        if (text.isEmpty() || isVoiceHangup(text)) return
        phase(VoicePhase.WAITING)
        val answer = reply(text) ?: error("답변을 받지 못했어요. 채팅에서 다시 보낼 수 있어요.")
        currentCoroutineContext().ensureActive()
        phase(VoicePhase.SPEAKING)
        speak(answer)
    }
}
