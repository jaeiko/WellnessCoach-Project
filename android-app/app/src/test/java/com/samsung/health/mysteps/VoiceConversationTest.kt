package com.samsung.health.mysteps

import com.samsung.health.mysteps.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class VoiceConversationTest {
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
