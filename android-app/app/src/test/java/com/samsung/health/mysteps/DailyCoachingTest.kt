package com.samsung.health.mysteps

import com.samsung.health.mysteps.domain.*
import com.samsung.health.wellness.link.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DailyCoachingTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val now = Instant.parse("2026-12-05T04:00:00Z").toEpochMilli()
    private val minute = 60_000L
    private val hour = DailyCoaching.HOUR

    @Test fun requestedReminderFollowsOnlyTheSameUnansweredSuggestion() {
        val current = com.samsung.health.mysteps.data.DailySettings(true, true, false, "", "잠깐 쉬어요", 0L, suggestedAt = 50L)
        val worker = com.samsung.health.mysteps.background.SuggestionReminder
        assertTrue(worker.shouldDeliver(current, 50, 100))
        assertFalse(worker.shouldDeliver(current.copy(outcome = "해봤어요"), 50, 100))
        assertFalse(worker.shouldDeliver(current.copy(pausedUntil = 110), 50, 100))
        assertFalse(worker.shouldDeliver(current.copy(automatic = false), 50, 100))
        assertFalse(worker.shouldDeliver(current, 40, 100))
    }

    @Test fun wirePreservesZeroAndStampsWhileFilteringInvalidAndExpiredSamples() {
        val zero = WatchReading(WatchMetric.SESSION_STEPS, 0.0, now)
        val past = WatchReading(WatchMetric.HEART, 73.0, now - minute)
        val packet = WatchPacket(now - hour, now, false, listOf(zero, past, WatchReading(WatchMetric.OXYGEN, 130.0, now),
            WatchReading(WatchMetric.DISTANCE, 1200.0, now - 25 * hour)))
        val actual = WatchPacket.decode(packet.encode(), now)!!
        assertEquals(listOf(zero, past), actual.readings)
        assertEquals("지난 측정", past.kind(now))
        assertEquals("최근 실측", past.copy(at = now - 44_000).kind(now))
        assertEquals("연동 시작 이후 누계", zero.kind(now))
        assertEquals("일일 누계", zero.copy(metric = WatchMetric.STEPS).kind(now))
    }

    @Test fun receiverRejectsFuturePacketsDuplicatesAndMeasurementsAfterStop() {
        val packet = WatchPacket(now - hour, now, false, listOf(WatchReading(WatchMetric.HEART, 78.0, now)))
        assertNull(WatchPacket.decode(packet.encode(), now - minute))
        assertNull(WatchPacket.decode(packet.copy(stopped = true).encode(), now))
        assertNull(WatchPacket.decode(packet.copy(readings = packet.readings + packet.readings).encode(), now))
        assertNull(WatchPacket.decode(ByteArray(4200), now))
        assertFalse(packet.follows(packet, true, now))
        assertFalse(packet.copy(sent = now - 1).follows(packet, true, now))
        val stopped = packet.copy(sent = now + 1, stopped = true, readings = emptyList())
        assertTrue(stopped.follows(packet, true, now + 1))
        assertFalse(packet.copy(sent = now + 2).follows(stopped, true, now + 2))
        assertTrue(packet.copy(session = now + 2, sent = now + 2).follows(stopped, true, now + 2))
        assertFalse(packet.follows(packet, false, now + 20_000))
        assertTrue(packet.follows(packet, false, now + 91_000))
    }

    @Test fun dailyActivityUsesMeasuredIncreaseOnSameCounterAndSameDay() {
        val before = WatchReading(WatchMetric.SESSION_STEPS, 12.0, now - 15 * minute)
        val after = before.copy(value = 633.0, at = now)
        val event = DailyCoaching.activityEvent(before, after, zone, now)!!
        assertTrue("621걸음" in event.reason && "15분" in event.reason)
        assertNull(DailyCoaching.activityEvent(null, after, zone, now))
        assertNull(DailyCoaching.activityEvent(before, after.copy(metric = WatchMetric.STEPS), zone, now))
        assertNull(DailyCoaching.activityEvent(before, after.copy(value = 20.0), zone, now))
        assertNull(DailyCoaching.activityEvent(before, after, zone, now + 20 * minute))
        val midnight = Instant.parse("2026-12-04T15:02:00Z").toEpochMilli()
        assertNull(DailyCoaching.activityEvent(before.copy(at = midnight - 15 * minute), after.copy(at = midnight), zone, midnight))
    }

    @Test fun dailyCheckInCanStartDuringOrdinaryWearAndNeedsAFreshReading() {
        val heart = WatchReading(WatchMetric.HEART, 76.0, now)
        assertNotNull(DailyCoaching.everydayEvent(now - 30 * minute, heart, now, zone))
        assertNull(DailyCoaching.everydayEvent(now - 29 * minute, heart, now, zone))
        assertNull(DailyCoaching.everydayEvent(now - hour, heart.copy(at = now - minute), now, zone))
        assertNull(DailyCoaching.everydayEvent(now - hour, null, now, zone))
        assertNull(DailyCoaching.everydayEvent(now - 24 * hour, heart, now, zone))
    }

    @Test fun quietHoursSnoozeAndFrequencyAllApply() {
        assertTrue(DailyCoaching.eligible(now, zone, now - 4 * hour, 1, 0))
        assertFalse(DailyCoaching.eligible(now, zone, now - 3 * hour, 1, 0))
        assertFalse(DailyCoaching.eligible(now, zone, 0, 2, 0))
        assertFalse(DailyCoaching.eligible(now, zone, 0, 0, now + hour))
        assertFalse(DailyCoaching.eligible(now + 9 * hour, zone, 0, 0, 0))
        assertTrue(DailyCoaching.eligible(now + 12 * hour, zone, 0, 0, 0, 22 * 60, 7 * 60))
        assertFalse(DailyCoaching.eligible(now, zone, 0, 0, 0, 22 * 60, 7 * 60))
        assertTrue(DailyCoaching.eligible(now, zone, 0, 0, 0, 0, 0))
    }

    @Test fun coalescesRecordedEventsAndIgnoresOldOrMissingData() {
        val sleep = HealthReading("최근 수면 기록", 405.0, "분", now - hour)
        val records = listOf(sleep, sleep.copy(label = "최근 수면 구간", source = "Health Connect"),
            sleep.copy(label = "최근 운동 시간", at = now - 5 * hour),
            sleep.copy(label = "최근 식사 에너지", value = 0.0), sleep.copy(label = "수축기 혈압"))
        assertEquals(1, DailyCoaching.recordEvents(records, now).size)
    }
}
