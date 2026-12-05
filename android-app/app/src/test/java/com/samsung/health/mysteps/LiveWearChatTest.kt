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
            val permission = mockk<ArePermissionsGrantedUseCase>()
            coEvery { permission() } returns false
            val identity = mockk<UserIdentity>()
            every { identity.sharingAllowed } returns true
            coEvery { identity.credentials() } returns ("test" to "Bearer test")
            val api = mockk<ChatApiService>()
            val daily = mockk<DailyCoachGateway>()
            every { daily.settings } returns MutableStateFlow(DailySettings(true, false, false, "", "", 0))
            coEvery { daily.ask(any(), any()) } returns "76 bpm"
            val vm = MainViewModel(permission, mockk(), mockk(), api, identity, daily)
            advanceUntilIdle()
            vm.sendMessage("지금 심박이 몇이야?", attachDaily = true)
            advanceUntilIdle()
            assertEquals("76 bpm", vm.chatMessages.value.last().text)
            coVerify(exactly = 0) { api.sendMessage(any(), any()) }
            coEvery { api.sendMessage(any(), any()) } returns ChatResponse("지난 답변")
            vm.sendMessage("설문 다시 보기")
            advanceUntilIdle()
            assertEquals("지난 답변", vm.chatMessages.value.last().text)
            coVerify(exactly = 1) { api.sendMessage(match { it.message == "설문 다시 보기" }, any()) }
        } finally { Dispatchers.resetMain() }
    }
}
