package com.samsung.health.wellness.link

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Units and observation times are carried all the way to the coach. */
enum class WatchMetric(val key: String, val label: String, val unit: String, val isDaily: Boolean = false) {
    HEART("heart_rate", "심박수", "bpm"),
    OXYGEN("blood_oxygen", "측정한 산소포화도", "%"),
    SESSION_STEPS("steps_since_link", "연동 중 걸음", "걸음"),
    STEPS("steps_daily", "오늘 걸음", "걸음", true),
    DISTANCE("distance_daily", "오늘 이동 거리", "m", true),
    CALORIES("calories_daily", "오늘 총 소모 열량", "kcal", true),
    FLOORS("floors_daily", "오늘 오른 층", "층", true),
    ELEVATION("elevation_daily", "오늘 누적 상승 고도", "m", true);

    fun accepts(value: Double) = value.isFinite() && when (this) {
        HEART -> value > 0 && value <= 600
        OXYGEN -> value > 0 && value <= 100
        else -> value >= 0
    }
}

data class WatchReading(val metric: WatchMetric, val value: Double, val at: Long) {
    fun localDay(zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    fun isLive(now: Long) = now - at in -5_000L..45_000L
    fun kind(now: Long) = when {
        metric.isDaily -> "일일 누계"
        metric == WatchMetric.SESSION_STEPS -> "연동 시작 이후 누계"
        isLive(now) -> "최근 실측"
        else -> "지난 측정"
    }
}

data class WatchPacket(val session: Long, val sent: Long, val stopped: Boolean, val readings: List<WatchReading>) {
    fun follows(previous: WatchPacket?, sameNode: Boolean, now: Long): Boolean {
        if (previous == null) return true
        if (!sameNode) return previous.stopped || now - previous.sent >= 90_000
        return session > previous.session || (session == previous.session && !previous.stopped && sent > previous.sent)
    }

    fun encode(): ByteArray {
        val rows = JsonArray()
        for (reading in readings) rows.add(JsonArray().apply {
            add(reading.metric.key); add(reading.value); add(reading.at)
        })
        return JsonObject().apply {
            addProperty("session", session); addProperty("sent", sent); addProperty("stopped", stopped); add("readings", rows)
        }.toString().toByteArray(Charsets.UTF_8)
    }

    companion object {
        const val PATH = "/wellness/daily/v1"
        const val PHONE_CAPABILITY = "wellnesscoach_daily_phone"
        const val DAY_MS = 86_400_000L

        fun decode(bytes: ByteArray, now: Long): WatchPacket? {
            if (bytes.size !in 1..4096) return null
            return runCatching {
                val obj = JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject
                val session = obj["session"].asLong
                val sent = obj["sent"].asLong
                require(session > 0 && sent >= session && sent in now - DAY_MS..now + 5_000L)
                require(obj["stopped"].asJsonPrimitive.isBoolean)
                val stopped = obj["stopped"].asBoolean
                val rows = obj["readings"].asJsonArray
                require(rows.size() <= WatchMetric.entries.size && (!stopped || rows.size() == 0))
                val readings = rows.mapNotNull { row ->
                    val values = row.asJsonArray
                    require(values.size() == 3)
                    val metric = WatchMetric.entries.find { it.key == values[0].asString } ?: return@mapNotNull null
                    val value = values[1].asDouble
                    val at = values[2].asLong
                    if (metric.accepts(value) && at in now - DAY_MS..sent + 5_000L) WatchReading(metric, value, at) else null
                }
                require(readings.distinctBy { it.metric }.size == readings.size)
                WatchPacket(session, sent, stopped, readings)
            }.getOrNull()
        }
    }
}
