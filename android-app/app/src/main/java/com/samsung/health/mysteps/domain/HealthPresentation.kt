package com.samsung.health.mysteps.domain

import com.samsung.health.mysteps.data.model.SleepData
import com.samsung.health.mysteps.data.model.StepData
import java.time.LocalDate

fun stepProgress(count: Long, goal: Int): Float = if (goal > 0) (count.toFloat() / goal).coerceIn(0f, 1f) else 0f

fun sleepWindow(date: LocalDate) = date.minusDays(1).atTime(12, 0) to date.atTime(12, 0)

fun healthPayload(date: LocalDate, steps: StepData, sleep: SleepData?): Map<String, Any> {
    val result = mutableMapOf<String, Any>(
        "date" to date.toString(), "timezone" to java.time.ZoneId.systemDefault().id, "source" to "samsung_health")
    if (steps.count != null) result["exercise_data"] = listOf(mapOf("exercise_type" to "STEPS_DAILY", "stats" to mapOf(
            "total_steps" to steps.count, "goal" to steps.goal,
            "hourly_steps" to steps.hourly.associate { it.startTime.hour.toString() to it.count })))
    sleep?.let { result["sleep_data"] = mapOf("duration_minutes" to it.totalSleepMinutes,
        "stages" to it.stages.map { stage -> mapOf("stage" to stage.stage, "duration_minutes" to stage.durationMinutes) }) }
    return result
}
