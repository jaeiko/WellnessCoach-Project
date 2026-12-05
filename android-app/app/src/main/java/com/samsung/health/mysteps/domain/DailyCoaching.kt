package com.samsung.health.mysteps.domain

import com.samsung.health.wellness.link.*
import java.time.Instant
import java.time.ZoneId

data class CoachEvent(val id: String, val reason: String)

object DailyCoaching {
    const val HOUR = 3_600_000L
    fun day(now: Long, zone: ZoneId) = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    fun inWindow(now: Long, zone: ZoneId, start: Int, end: Int): Boolean {
        val minute = Instant.ofEpochMilli(now).atZone(zone).toLocalTime().toSecondOfDay() / 60
        return when {
            start == end -> true
            start < end -> minute in start until end
            else -> minute >= start || minute < end
        }
    }
    fun eligible(now: Long, zone: ZoneId, last: Long, count: Int, pauseUntil: Long,
                 start: Int = 8 * 60, end: Int = 22 * 60) =
        inWindow(now, zone, start, end) && now >= pauseUntil && (last == 0L || now - last >= 4 * HOUR) && count < 2

    fun activityEvent(before: WatchReading?, after: WatchReading?, zone: ZoneId, now: Long): CoachEvent? {
        if (before == null || after == null || before.metric !in setOf(WatchMetric.STEPS, WatchMetric.SESSION_STEPS) || after.metric != before.metric) return null
        if (before.localDay(zone) != after.localDay(zone) || after.localDay(zone) != day(now, zone)) return null
        if (now - after.at !in 0..15 * 60_000L || after.at - before.at !in 1..2 * HOUR) return null
        if (after.value - before.value < 500) return null
        val minutes = (after.at - before.at) / 60_000
        val steps = (after.value - before.value).toInt()
        return CoachEvent("walk-${after.at}", "같은 워치의 두 측정 사이 약 ${minutes}분 동안 ${steps}걸음이 추가됐어요.")
    }

    fun everydayEvent(firstContact: Long, last: WatchReading?, now: Long, zone: ZoneId): CoachEvent? {
        if (last == null || last.metric != WatchMetric.HEART || !last.isLive(now) || firstContact <= 0) return null
        if (last.at - firstContact < 30 * 60_000L || day(firstContact, zone) != day(now, zone)) return null
        return CoachEvent("everyday-${day(now, zone)}", "오늘 30분 이상 간격을 두고 착용 중 심박이 측정됐어요. " +
            "운동 여부나 건강 상태를 추정하지 말고, 지금 사용자 목표에 도움이 될 일상 제안이 있는지 살펴보세요.")
    }

    fun recordEvents(records: List<HealthReading>, now: Long): List<CoachEvent> =
        records.filter { it.label in setOf("최근 수면 기록", "최근 수면 구간", "최근 운동 시간", "최근 운동 구간", "최근 식사 에너지", "최근 물 섭취 기록")
                && it.value > 0 && now - it.at in 0..2 * HOUR }
            .sortedByDescending { it.at }.map {
                val type = it.label.split(' ')[1]
                CoachEvent("${type}-${it.at}", "${it.label}이 새로 들어왔어요.")
            }.distinctBy { it.id }
}
