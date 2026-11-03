package com.samsung.health.mysteps

import com.samsung.health.mysteps.domain.*
import com.samsung.health.mysteps.data.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HealthPresentationTest {
    @Test fun historicalSleepWindowUsesSelectedDate() {
        val (start, end) = sleepWindow(LocalDate.of(2025, 1, 1))
        assertEquals("2024-12-31T12:00", start.toString())
        assertEquals("2025-01-01T12:00", end.toString())
    }
    @Test fun progressHandlesOverGoalAndMissingGoal() {
        assertEquals(1f, stepProgress(16000, 6000))
        assertEquals(0f, stepProgress(2000, 0))
        assertEquals(0f, stepProgress(-1, 6000))
    }
    @Test fun zeroStepsAndMissingSleepAreSeparate() {
        val date = LocalDate.of(2026, 10, 1)
        val payload = healthPayload(date, StepData(0, 6000, arrayListOf()), null)
        assertEquals("2026-10-01", payload["date"])
        assertFalse(payload.containsKey("sleep_data"))
        val exercise = (payload["exercise_data"] as List<*>).first() as Map<*, *>
        assertEquals(0L, (exercise["stats"] as Map<*, *>)["total_steps"])
    }
}
