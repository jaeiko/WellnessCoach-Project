package com.samsung.health.mysteps.domain

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.time.Duration
import com.samsung.health.mysteps.data.model.SleepData
import com.samsung.health.mysteps.data.model.SleepStage
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlin.reflect.KClass

/** Reads only Samsung Health's shared records, even if other apps can also write to Health Connect. */
class HealthConnectRecords @Inject constructor(@ApplicationContext private val context: Context) {
    companion object {
        const val SOURCE = "Health Connect · Samsung Health"
        private val origin = setOf(DataOrigin("com.sec.android.app.shealth"))
        private val types = setOf(StepsRecord::class, SleepSessionRecord::class, ExerciseSessionRecord::class,
            HeartRateRecord::class, RestingHeartRateRecord::class, HeartRateVariabilityRmssdRecord::class,
            RespiratoryRateRecord::class, OxygenSaturationRecord::class, DistanceRecord::class, ActiveCaloriesBurnedRecord::class,
            WeightRecord::class, BodyFatRecord::class, HydrationRecord::class, NutritionRecord::class)
        val STEPS = HealthPermission.getReadPermission(StepsRecord::class)
        val SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
        val dashboardPermissions = setOf(STEPS, SLEEP)
        val readPermissions = types.map { HealthPermission.getReadPermission(it) }.toSet()
        const val BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    }

    fun status() = HealthConnectClient.getSdkStatus(context)
    fun available() = status() == HealthConnectClient.SDK_AVAILABLE
    suspend fun grantedReadPermissions(): Set<String> {
        if (!available()) return emptySet()
        return try { client().permissionController.getGrantedPermissions().intersect(readPermissions) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { emptySet() }
    }

    suspend fun daySteps(date: LocalDate): Long? {
        val zone = ZoneId.systemDefault()
        val window = TimeRangeFilter.between(date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant())
        return client().aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), window, origin))[StepsRecord.COUNT_TOTAL]
    }

    suspend fun nightSleep(date: LocalDate): SleepData? {
        val zone = ZoneId.systemDefault()
        val (start, end) = sleepWindow(date)
        val from = start.atZone(zone).toInstant()
        val until = end.atZone(zone).toInstant()
        val window = TimeRangeFilter.between(from.minus(Duration.ofDays(1)), until)
        val sessions = mutableListOf<SleepSessionRecord>()
        var token: String? = null
        do {
            val page = client().readRecords(ReadRecordsRequest(SleepSessionRecord::class, window, origin, pageToken = token))
            sessions.addAll(page.records.filter { it.endTime > from && it.endTime <= until })
            token = page.pageToken
        } while (token != null)
        if (sessions.isEmpty()) return null
        // Duplicate and overlapping sessions must not double the duration or the stage totals.
        val stages = mutableMapOf<Int, Long>()
        var seconds = 0L
        var coveredUntil = from
        for (session in sessions.sortedWith(compareBy<SleepSessionRecord> { it.startTime }.thenByDescending { it.endTime })) {
            val begin = maxOf(from, session.startTime, coveredUntil)
            if (begin >= session.endTime) continue
            val parts = session.stages.sortedBy { it.startTime }
            var awake = 0L
            for (part in parts) {
                val duration = Duration.between(maxOf(begin, part.startTime), minOf(session.endTime, part.endTime)).seconds
                if (duration <= 0) continue
                stages[part.stage] = (stages[part.stage] ?: 0) + duration
                if (part.stage in setOf(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
                        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED)) awake += duration
            }
            seconds += (Duration.between(begin, session.endTime).seconds - awake).coerceAtLeast(0)
            coveredUntil = session.endTime
        }
        return SleepData((seconds / 60).toInt(), stages.map { (type, duration) ->
            val label = when (type) {
                SleepSessionRecord.STAGE_TYPE_DEEP -> "DEEP"
                SleepSessionRecord.STAGE_TYPE_LIGHT -> "LIGHT"
                SleepSessionRecord.STAGE_TYPE_REM -> "REM"
                SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> "AWAKE"
                else -> "UNKNOWN"
            }
            SleepStage(label, (duration / 60).toInt())
        })
    }
    private fun client() = HealthConnectClient.getOrCreate(context)
    fun supportsBackground() = available() && client().features.getFeatureStatus(
        HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    suspend fun latest(background: Boolean, now: Instant = Instant.now()): List<HealthReading> {
        if (!available()) return emptyList()
        val client = client()
        val granted = client.permissionController.getGrantedPermissions()
        if (background && BACKGROUND !in granted) return emptyList()
        val since = now.minus(Duration.ofDays(1))
        val window = TimeRangeFilter.between(since, now)
        val result = mutableListOf<HealthReading>()
        fun add(label: String, value: Number?, unit: String, at: Instant, total: Boolean = false) {
            if (value != null && value.toDouble().isFinite() && at >= since && at <= now)
                result.add(HealthReading(label, value.toDouble(), unit, at.toEpochMilli(), total, SOURCE))
        }
        suspend fun <T : Record> read(type: KClass<T>, consume: (T) -> Unit) {
            if (HealthPermission.getReadPermission(type) !in granted) return
            try {
                client.readRecords(ReadRecordsRequest(type, window, origin, ascendingOrder = false, pageSize = 1))
                    .records.firstOrNull()?.let(consume)
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        val today = now.atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant()
        val todayFilter = if (today < now) TimeRangeFilter.between(today, now) else null
        suspend fun <T : Any> total(type: KClass<out Record>, metric: androidx.health.connect.client.aggregate.AggregateMetric<T>,
                                   label: String, unit: String, number: (T) -> Number) {
            if (todayFilter == null || HealthPermission.getReadPermission(type) !in granted) return
            try {
                val value = client.aggregate(AggregateRequest(setOf(metric), todayFilter, origin))[metric] ?: return
                add(label, number(value), unit, now, true)
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        total(StepsRecord::class, StepsRecord.COUNT_TOTAL, "오늘 걸음", "걸음") { it }
        total(DistanceRecord::class, DistanceRecord.DISTANCE_TOTAL, "오늘 이동 거리", "m") { it.inMeters }
        total(ActiveCaloriesBurnedRecord::class, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, "오늘 활동 소모 열량", "kcal") { it.inKilocalories }
        read(SleepSessionRecord::class) { r ->
            val sleepStages = setOf(SleepSessionRecord.STAGE_TYPE_SLEEPING, SleepSessionRecord.STAGE_TYPE_LIGHT,
                SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_REM)
            val asleep = r.stages.filter { it.stage in sleepStages }
            if (asleep.isEmpty()) add("최근 수면 구간", Duration.between(r.startTime, r.endTime).toMinutes(), "분", r.endTime)
            else add("최근 수면 기록", asleep.sumOf { Duration.between(it.startTime, it.endTime).seconds } / 60, "분", r.endTime)
        }
        read(ExerciseSessionRecord::class) { add("최근 운동 구간", Duration.between(it.startTime, it.endTime).toMinutes(), "분", it.endTime) }
        read(HeartRateRecord::class) { r -> r.samples.maxByOrNull { it.time }?.let { add("심박 기록", it.beatsPerMinute, "bpm", it.time) } }
        read(RestingHeartRateRecord::class) { add("안정 시 심박 기록", it.beatsPerMinute, "bpm", it.time) }
        read(HeartRateVariabilityRmssdRecord::class) { add("심박변이도 (RMSSD)", it.heartRateVariabilityMillis, "ms", it.time) }
        read(RespiratoryRateRecord::class) { add("호흡수 기록", it.rate, "회/분", it.time) }
        read(OxygenSaturationRecord::class) { add("산소포화도 기록", it.percentage.value, "%", it.time) }
        read(HydrationRecord::class) { add("최근 물 섭취 기록", it.volume.inMilliliters, "mL", it.endTime) }
        read(NutritionRecord::class) { add("최근 식사 에너지", it.energy?.inKilocalories, "kcal", it.endTime) }
        read(WeightRecord::class) { add("체중", it.weight.inKilograms, "kg", it.time) }
        read(BodyFatRecord::class) { add("체지방률", it.percentage.value, "%", it.time) }
        return result
    }
}
