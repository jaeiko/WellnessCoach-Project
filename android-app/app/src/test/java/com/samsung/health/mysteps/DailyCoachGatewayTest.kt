package com.samsung.health.mysteps

import com.samsung.health.mysteps.data.*
import com.samsung.health.mysteps.data.api.*
import com.samsung.health.mysteps.domain.*
import com.samsung.health.wellness.link.*
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DailyCoachGatewayTest {
    private val store = mockk<DailyCoachStore>()
    private val identity = mockk<UserIdentity>()
    private val samsung = mockk<SamsungDailyRecords>()
    private val connect = mockk<HealthConnectRecords>()
    private val api = mockk<ChatApiService>()
    private val gateway = DailyCoachGateway(store, identity, samsung, connect, api)
    private val state = MutableStateFlow(DailySettings(true, true, true, "앉은 채로 쉬기", "", 0, true))
    private val now = System.currentTimeMillis()
    private val request = slot<DailyRequest>()
    private val token = "Bearer test"
    @Before fun configure() {
        every { store.settings } returns state
        every { store.personalContext(any()) } returns ""
        every { store.generation() } returns 8L
        every { store.eligible(any()) } returns true
        every { store.wearEvents(any()) } returns listOf(CoachEvent("everyday", "일상 체크인"))
        every { store.readings(any()) } returns listOf(WatchReading(WatchMetric.HEART, 76.0, now - 2000))
        every { store.claim(any(), any()) } answers { firstArg<List<CoachEvent>>().firstOrNull() }
        every { store.publish(any(), 8L, any(), any()) } returns true
        every { identity.coachStyle } returns "웰시코기 웰코"
        every { identity.practice } returns MutableStateFlow(null)
        every { identity.sharingAllowed } returns true
        coEvery { identity.credentials() } returns ("test_user" to token)
        coEvery { samsung.latest(any()) } returns listOf(HealthReading("심박 기록", 103.0, "bpm", now - 2 * DailyCoaching.HOUR))
        coEvery { connect.latest(any(), any()) } returns emptyList()
    }

    @Test fun explicitPracticeTodayKeepsBackgroundCoachingQuiet() = runTest {
        every { identity.practice } returns MutableStateFlow(PracticeEntry("eyes", "눈 쉬기", java.time.LocalDate.now().toString()))
        assertNull(gateway.checkIn())
        coVerify(exactly = 0) { api.dailyCoach(any(), any()) }
        verify(exactly = 0) { store.claim(any(), any()) }
    }

    @Test fun sendsConsentedContextWithUnitsSourceTimeAndUserGoal() = runTest {
        coEvery { api.dailyCoach(capture(request), token) } returns DailyReply("""{"action":"offer","text":"휴식할까요?"}""")
        assertEquals("휴식할까요?", gateway.checkIn())
        assertEquals("reflect", request.captured.kind)
        assertEquals("test_user", request.captured.userId)
        assertTrue(request.captured.text.contains("Wear OS 최근 실측 · 심박수 76.0 bpm"))
        assertTrue(request.captured.text.contains("Samsung Health 동기화 기록 · 심박 기록 103.0 bpm"))
        assertTrue(request.captured.text.contains(state.value.goal))
        coVerify { connect.latest(true, any()) }
        verify(exactly = 1) { store.publish("휴식할까요?", 8L, any()) }
    }

    @Test fun revokedConsentAndUnclaimedEventsNeverReachModel() = runTest {
        every { identity.sharingAllowed } returns false
        assertNull(gateway.checkIn())
        assertNull(gateway.chatContext())
        coVerify(exactly = 0) { samsung.latest(any()) }
        every { identity.sharingAllowed } returns true
        every { store.claim(any(), any()) } returns null
        assertNull(gateway.checkIn())
        coVerify(exactly = 0) { api.dailyCoach(any(), any()) }
    }

    @Test fun skipInvalidRepliesAndInFlightRevocationDoNotNotify() = runTest {
        for (reply in listOf("""{"action":"skip"}""", "형식이 다른 답", """{"action":"offer","text":123}""")) {
            coEvery { api.dailyCoach(any(), token) } returns DailyReply(reply)
            assertNull(gateway.checkIn())
        }
        coEvery { api.dailyCoach(any(), token) } coAnswers {
            every { identity.sharingAllowed } returns false
            DailyReply("""{"action":"offer","text":"권한 철회 뒤의 제안"}""")
        }
        assertNull(gateway.checkIn())
        verify(exactly = 0) { store.publish(any(), any(), any(), any()) }
    }

    @Test fun healthConnectContinuesAfterSamsungErrorAndPreservesSource() = runTest {
        coEvery { samsung.latest(any()) } throws IllegalStateException("partner scope unavailable")
        coEvery { connect.latest(false, any()) } returns listOf(HealthReading("심박변이도 (RMSSD)", 42.0, "ms", now,
            source = HealthConnectRecords.SOURCE))
        val context = gateway.chatContext()!!
        assertTrue(context.contains("Health Connect · Samsung Health 동기화 기록 · 심박변이도 (RMSSD) 42.0 ms"))
        coVerify(exactly = 0) { api.dailyCoach(any(), any()) }
    }

    @Test fun overlappingSourcesAreCountedOnceAndPermissionToggleExcludesThatSource() = runTest {
        val latest = HealthReading("심박 기록", 88.0, "bpm", now, source = HealthConnectRecords.SOURCE)
        coEvery { connect.latest(false, any()) } returns listOf(latest)
        assertEquals(listOf(latest), gateway.synced())
        state.value = state.value.copy(healthConnect = false)
        assertEquals(listOf(103.0), gateway.synced().map { it.value })
    }

    @Test fun noWatchUsesPersonalContextPriorResponseAndOnlyAnExplicitGoalCanOpenCareMap() = runTest {
        every { store.readings(any()) } returns emptyList()
        every { store.wearEvents(any()) } returns emptyList()
        every { store.personalContext(any()) } returns "오늘 남긴 컨디션: 피곤해요\n오늘 남긴 활동: 야근"
        val feedback = "지난 제안: 산책 / 사용자 응답: 건너뛰었어요"
        state.value = state.value.copy(goal = "퇴근하고 근처 내과 위치를 찾고 싶어", lastFeedback = feedback)
        coEvery { api.dailyCoach(capture(request), token) } returns DailyReply("""{"action":"offer","text":"근처 내과를 지도로 볼까요?","tool":"nearby_care"}""")
        assertNotNull(gateway.checkIn())
        assertTrue(request.captured.text.contains("야근"))
        assertTrue(request.captured.text.contains(feedback))
        verify { store.publish(any(), 8L, any(), true) }
        state.value = state.value.copy(goal = "야근 뒤 가볍게 쉬기")
        gateway.checkIn()
        verify { store.publish(any(), 8L, any(), false) }
    }

    @Test fun longQuestionsKeepTheirEndAndFitTheServerLimit() = runTest {
        val query = "질".repeat(1598) + "끝?"
        coEvery { samsung.latest(any()) } returns (1..80).map { HealthReading("항목 $it", 12.0, "단위", now) }
        coEvery { api.dailyCoach(capture(request), token) } returns DailyReply("응답")
        assertEquals("응답", gateway.ask(query))
        assertTrue(request.captured.text.endsWith(query))
        assertTrue(request.captured.text.length <= 4000)
    }
}
