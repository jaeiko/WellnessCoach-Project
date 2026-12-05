package com.samsung.health.mysteps

import com.samsung.health.mysteps.data.*
import com.samsung.health.mysteps.data.api.ChatApiService
import com.samsung.health.mysteps.data.model.ChatResponse
import com.samsung.health.mysteps.domain.*
import com.samsung.health.mysteps.presentation.MainViewModel
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveWearChatTest {
    @Test fun currentWearReadingCanBeAskedWithoutSamsungPermissionsOrASurvey() = runTest {
        assumeFalse(BuildConfig.WELLNESS_DEMO)
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val history = mockk<HealthHistory>()
            coEvery { history.day(any()) } returns DayHistory(HistoryAccess(), com.samsung.health.mysteps.data.model.StepData(null, 0, arrayListOf()), null)
            val identity = mockk<UserIdentity>()
            every { identity.verifiedPhoneUid } returns "phone-fixture"
            every { identity.healthSetupComplete("phone-fixture") } returns true
            every { identity.coachStyle } returns "웰시코기 웰코"
            every { identity.sharingAllowed } returns true
            every { identity.commands } returns ChatCommands(java.io.File("../../mobile-ui/chat-commands.tsv").readText())
            every { identity.pocket.run(any(),any()) } answers { org.json.JSONObject().put("context",org.json.JSONObject()) }
            every { identity.practice } returns kotlinx.coroutines.flow.MutableStateFlow(null)
            every { identity.recentChat() } returns emptyList()
            every { identity.chatSession() } returns "session_test"
            every { identity.rememberChat(any()) } just Runs
            coEvery { identity.credentials() } returns ("test" to "Bearer test")
            val api = mockk<ChatApiService>()
            val daily = mockk<DailyCoachGateway>()
            every { daily.settings } returns MutableStateFlow(DailySettings(true, false, false, "", "", 0))
            coEvery { daily.ask(any(), any(), any()) } returns "76 bpm"
            val vm = MainViewModel(history, api, identity, daily)
            advanceUntilIdle()
            vm.sendMessage("지금 심박이 몇이야?", attachDaily = true)
            advanceUntilIdle()
            assertEquals("76 bpm", vm.chatMessages.value.last().text)
            coVerify(exactly = 0) { api.sendMessage(any(), any()) }
            coEvery { api.dailyCoach(any(), any()) } returns com.samsung.health.mysteps.data.api.DailyReply("지금 연결한 심박 기록이 없어요.")
            vm.sendMessage("그 숫자가 얼마였지?", attachDaily = false)
            advanceUntilIdle()
            coVerify { api.dailyCoach(match { req -> req.history.none { "76" in it["text"].orEmpty() } && "사용자가 이번 대화에 연결한 기록:" !in req.text }, any()) }
            coVerify(exactly = 0) { api.sendMessage(any(), any()) }
            coEvery { api.sendMessage(any(), any()) } returns ChatResponse("지난 답변")
            every { identity.sharingAllowed } returns false
            vm.refreshPrivacy()
            vm.sendMessage("근처 내과 찾아줘")
            assertEquals("내과", vm.chatMessages.value.last().nearbyCategory)
            coVerify(exactly = 0) { api.sendMessage(any(), any()) }
            every { identity.sharingAllowed } returns true
            vm.refreshPrivacy()
            vm.sendMessage("설문 다시 보기")
            advanceUntilIdle()
            assertEquals("지난 답변", vm.chatMessages.value.last().text)
            coVerify(exactly = 1) { api.sendMessage(match { it.message == "설문 다시 보기" }, any()) }
            coEvery { api.dailyCoach(any(), any()) } returns com.samsung.health.mysteps.data.api.DailyReply("지난 답변")
            vm.sendMessage("수면 기록도 봐주고 근처 내과도 찾아줘")
            advanceUntilIdle()
            assertEquals("내과", vm.chatMessages.value.last().nearbyCategory)
            assertEquals("지난 답변", vm.chatMessages.value.last().text)
            coVerify { api.dailyCoach(match { "수면 기록" in it.text }, any()) }
        } finally { Dispatchers.resetMain() }
    }
}
