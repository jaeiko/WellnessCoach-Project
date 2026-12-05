package com.samsung.health.mysteps

import com.samsung.health.mysteps.data.UserIdentity
import com.samsung.health.mysteps.data.api.ChatApiService
import com.samsung.health.mysteps.data.model.ChatResponse
import com.samsung.health.mysteps.domain.*
import com.samsung.health.mysteps.presentation.MainViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class PersonaViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = mockk<ChatApiService>()
    private val identity = mockk<UserIdentity>(relaxed = true)
    private lateinit var vm: MainViewModel
    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        every { identity.coachStyle } returns "웰시코기 웰코"
        every { identity.sharingAllowed } returns true
        every { identity.commands } returns ChatCommands(java.io.File("../../mobile-ui/chat-commands.tsv").readText())
        every { identity.pocket.run(any(),any()) } answers { org.json.JSONObject().put("context",org.json.JSONObject()) }
            every { identity.practice } returns kotlinx.coroutines.flow.MutableStateFlow(null)
            every { identity.recentChat() } returns emptyList()
        every { identity.chatSession() } returns "session_test"
        every { identity.rememberChat(any()) } just Runs
        coEvery { identity.credentials() } returns ("demo_persona" to null)
        vm = MainViewModel(mockk(), api, identity, mockk(relaxed = true))
    }
    @After fun cleanup() { Dispatchers.resetMain() }

    @Test fun rapidDateChangesKeepLatestRecords() = runTest(dispatcher) {
        val date = LocalDate.now().minusDays(5)
        vm.onDateSelected(date.minusDays(1)); vm.onDateSelected(date)
        advanceUntilIdle()
        assertEquals(date, vm.selectedDate.value)
        assertEquals(4280L + date.dayOfMonth * 37L, vm.state.value.steps.count)
    }
    @Test fun doubleSendCannotOverwriteReplies() = runTest(dispatcher) {
        advanceUntilIdle()
        coEvery { api.sendMessage(any(), any()) } coAnswers { delay(100); ChatResponse("답변") }
        vm.sendMessage("첫 메시지"); vm.sendMessage("중복 메시지")
        assertTrue(vm.isSending.value)
        advanceUntilIdle()
        coVerify(exactly = 1) { api.sendMessage(any(), any()) }
        assertEquals("답변", vm.chatMessages.value.last().text)
        assertFalse(vm.isSending.value)
    }
    @Test fun selectedDateSnapshotDoesNotChangeWhileSending() = runTest(dispatcher) {
        val date = LocalDate.now().minusDays(5)
        vm.onDateSelected(date); advanceUntilIdle()
        coEvery { api.sendMessage(any(), any()) } returns ChatResponse("답변")
        vm.sendMessage("선택한 기록 분석해줘", attachRecords = true)
        vm.onDateSelected(LocalDate.now())
        advanceUntilIdle()
        coVerify { api.sendMessage(match { it.healthData?.get("date") == date.toString() }, any()) }
    }
    @Test fun retryKeepsOriginalDayAndUnderstandsOrdinaryHealthQuestions() = runTest(dispatcher) {
        val first = LocalDate.now().minusDays(2)
        vm.onDateSelected(first)
        advanceUntilIdle()
        val requests = mutableListOf<com.samsung.health.mysteps.data.model.ChatRequest>()
        coEvery { api.sendMessage(capture(requests), any()) } coAnswers {
            if (requests.size == 1) throw java.io.IOException("offline")
            ChatResponse("답변")
        }
        vm.sendMessage("이날 얼마나 걸었어?", attachRecords = true)
        advanceUntilIdle()
        vm.onDateSelected(first.plusDays(1))
        advanceUntilIdle()
        vm.retryMessage()
        advanceUntilIdle()
        assertEquals(first.toString(), requests.first().healthData?.get("date"))
        assertEquals(requests.first().healthData, requests.last().healthData)
    }
    @Test fun healthWordsAloneDoNotAttachPrivateMeasurements() = runTest(dispatcher) {
        advanceUntilIdle()
        coEvery { api.sendMessage(any(), any()) } returns ChatResponse("수면에 대한 설명")
        vm.sendMessage("수면이 뭐야?", attachRecords = false)
        advanceUntilIdle()
        coVerify { api.sendMessage(match { it.healthData == null }, any()) }
    }

    @Test fun revokingAndRegrantingDropsPendingReplyAndRetry() = runTest(dispatcher) {
        advanceUntilIdle()
        coEvery { api.sendMessage(any(), any()) } coAnswers { delay(1000); ChatResponse("옛 답변") }
        vm.sendMessage("동의를 철회할 대화")
        runCurrent()
        vm.setSharingAllowed(false)
        vm.setSharingAllowed(true)
        advanceUntilIdle()
        vm.retryMessage()
        assertEquals(1, vm.chatMessages.value.size)
        assertNull(vm.failedMessage.value)
        assertFalse(vm.isSending.value)
    }

    @Test fun networkFailureKeepsRetryAndResetsSending() = runTest(dispatcher) {
        advanceUntilIdle()
        coEvery { api.sendMessage(any(), any()) } throws java.io.IOException("offline")
        vm.sendMessage("안녕"); advanceUntilIdle()
        assertEquals("안녕", vm.failedMessage.value)
        assertFalse(vm.isSending.value)
        coEvery { api.sendMessage(any(), any()) } returns ChatResponse("다시 연결됐어요")
        vm.retryMessage(); advanceUntilIdle()
        assertEquals(1, vm.chatMessages.value.count { it.sender == com.samsung.health.mysteps.data.model.Sender.USER })
        assertNull(vm.failedMessage.value)
        assertEquals("다시 연결됐어요", vm.chatMessages.value.last().text)
    }
}
