package com.samsung.health.mysteps

import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.health.mysteps.data.model.SleepData
import com.samsung.health.mysteps.data.model.StepData
import com.samsung.health.mysteps.domain.*
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HealthHistoryTest {
    private val connect = mockk<HealthConnectRecords>()
    private val samsung = mockk<HealthDataStore>()
    private val steps = mockk<ReadStepDataUseCase>()
    private val sleep = mockk<ReadSleepDataUseCase>()
    private val readGoal = mockk<ReadStepGoalFromTodayUseCase>()
    private val history = HealthHistory(connect, samsung, steps, sleep, readGoal)
    private val day = LocalDate.of(2026, 12, 3)

    @Test fun oneOtherHealthConnectGrantIsEnoughToStartCoaching() = runTest {
        val heart = androidx.health.connect.client.permission.HealthPermission.getReadPermission(
            androidx.health.connect.client.records.HeartRateRecord::class)
        coEvery { connect.grantedReadPermissions() } returns setOf(heart)
        coEvery { samsung.getGrantedPermissions(any()) } returns emptySet()
        val access = history.access()
        assertTrue(access.any)
        assertFalse(access.steps)
        assertFalse(access.sleep)
    }

    @Test fun sleepPermissionAloneShowsTheNightEvenWhenSamsungIsUnavailable() = runTest {
        coEvery { connect.grantedReadPermissions() } returns setOf(HealthConnectRecords.SLEEP)
        coEvery { samsung.getGrantedPermissions(any()) } throws IllegalStateException()
        coEvery { connect.nightSleep(day) } returns SleepData(310, emptyList())
        val data = history.day(day)
        assertTrue(data.access.any)
        assertFalse(data.access.steps)
        assertNull(data.steps.count)
        assertEquals(310, data.sleep?.totalSleepMinutes)
        coVerify(exactly = 0) { steps(any(), any()) }
    }

    @Test fun zeroStepsIsARecordAndDoesNotGetAddedToOrReplacedByAnotherSource() = runTest {
        coEvery { connect.daySteps(day) } returns 0L
        val data = history.day(day, HistoryAccess(connectSteps = true, samsungSteps = true))
        assertEquals(0L, data.steps.count)
        coVerify(exactly = 0) { steps(any(), any()) }
        coVerify(exactly = 0) { connect.nightSleep(any()) }
    }

    @Test fun samsungGoalIsOptionalWhenConnectAlreadyHasSteps() = runTest {
        coEvery { connect.daySteps(day) } returns 630L
        coEvery { readGoal(day) } returns 3200 andThenThrows IllegalStateException()
        val granted = HistoryAccess(connectSteps = true, samsungGoal = true)
        assertEquals(3200, history.day(day, granted).steps.goal)
        assertEquals(630L, history.day(day, granted).steps.count)
    }

    @Test fun emptyOrFailedConnectFallsBackToSamsungWithoutGoalPermission() = runTest {
        coEvery { connect.daySteps(day) } returns null andThenThrows IllegalStateException()
        coEvery { steps(day, false) } returns StepData(345L, 0, arrayListOf())
        repeat(2) {
            val data = history.day(day, HistoryAccess(connectSteps = true, samsungSteps = true))
            assertEquals(345L, data.steps.count)
            assertFalse(data.stepsFailed)
        }
        coVerify(exactly = 2) { steps(day, false) }
    }
}
