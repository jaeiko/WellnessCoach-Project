package com.samsung.health.mysteps

import com.samsung.health.mysteps.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class VoiceConversationTest {
    @Test fun acceptsNaturalHangupButNotQuotedOrNegatedRequests() {
        for (text in listOf("웰코야, 이제 끊자", "웰시코기야 통화 종료", "이제 끊자", "전화 끊어주세요!", "통화 마칠게요.", "통화 그만")) assertTrue(text, isVoiceHangup(text))
        for (text in listOf("통화 종료라는 말이 뭐야?", "전화 끊지 마", "끝나면 전화 끊어줘", "커피를 끊을게")) assertFalse(text, isVoiceHangup(text))
    }
    @Test fun listensAgainOnlyAfterPlaybackAndTheHangupWordIsNeverSent() = runTest {
        val spoken = ArrayDeque(listOf("오늘 수면은?", "그럼 오후엔?", "통화 종료"))
        val events = mutableListOf<String>()
        voiceConversation({ events += "listen"; spoken.removeFirst() }, { text ->
            events += "send $text"; "답변"
        }, { events += "speak" }, {})
        assertEquals(listOf("listen", "send 오늘 수면은?", "speak", "listen", "send 그럼 오후엔?", "speak", "listen"), events)
    }
    @Test fun hangingUpDuringARequestCannotStartPlaybackOrReopenTheMicrophone() = runTest {
        val requested = CompletableDeferred<Unit>()
        var listens = 0
        var speaks = 0
        val job = launch {
            voiceConversation({ listens++; "질문" }, { requested.complete(Unit); awaitCancellation() }, { speaks++ }, {})
        }
        requested.await()
        job.cancelAndJoin()
        assertEquals(1, listens)
        assertEquals(0, speaks)
    }
}
