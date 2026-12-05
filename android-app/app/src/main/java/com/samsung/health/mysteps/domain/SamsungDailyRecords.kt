package com.samsung.health.mysteps.domain

import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.Field
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.*
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

data class HealthReading(val label: String, val value: Double, val unit: String, val at: Long, val total: Boolean = false,
                       val source: String = "Samsung Health")

/** Only read the types individually granted by the Samsung Health permission screen. */
class SamsungDailyRecords @Inject constructor(private val store: HealthDataStore) {
    companion object {
        private val types = listOf(DataTypes.STEPS, DataTypes.ACTIVITY_SUMMARY, DataTypes.SLEEP, DataTypes.HEART_RATE, DataTypes.BLOOD_OXYGEN, DataTypes.EXERCISE,
            DataTypes.FLOORS_CLIMBED, DataTypes.SKIN_TEMPERATURE, DataTypes.BODY_TEMPERATURE,
            DataTypes.BODY_COMPOSITION, DataTypes.NUTRITION, DataTypes.WATER_INTAKE,
            DataTypes.BLOOD_PRESSURE, DataTypes.BLOOD_GLUCOSE, DataTypes.ENERGY_SCORE)
        val permissions = types.map { Permission.of(it, AccessType.READ) }.toSet()
    }

    suspend fun latest(now: Instant = Instant.now()): List<HealthReading> {
        val granted = store.getGrantedPermissions(permissions)
        val since = now.minus(Duration.ofDays(1))
        val filter = InstantTimeFilter.of(since, now)
        val result = mutableListOf<HealthReading>()

        suspend fun read(type: DataType, query: () -> ReadDataRequest<HealthDataPoint>, extract: (HealthDataPoint, Long) -> Unit) {
            if (Permission.of(type, AccessType.READ) !in granted) return
            try {
                val point = store.readData(query()).dataList.firstOrNull() ?: return
                val time = point.endTime ?: point.startTime
                if (time >= since && time <= now) extract(point, time.toEpochMilli())
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* A missing partner scope must not hide other granted types. */ }
        }
        fun ReadDataRequest.DualTimeBuilder<HealthDataPoint>.recent() =
            setInstantTimeFilter(filter).setOrdering(Ordering.DESC).setLimit(1).build()
        fun add(label: String, value: Number?, unit: String, time: Long) {
            value?.toDouble()?.takeIf { it.isFinite() }?.let { result.add(HealthReading(label, it, unit, time)) }
        }
        suspend fun scalar(type: DataType, builder: ReadDataRequest.DualTimeBuilder<HealthDataPoint>, field: Field<Float>, label: String, unit: String) =
            read(type, { builder.recent() }) { point, at -> add(label, point.getValue(field), unit, at) }

        val local = now.atZone(ZoneId.systemDefault())
        val today = LocalTimeFilter.of(local.toLocalDate().atStartOfDay(), local.toLocalDateTime())
        suspend fun <T : Any> total(type: DataType, builder: AggregateRequest.LocalTimeBuilder<T>, label: String, unit: String, number: (T) -> Number) {
            if (Permission.of(type, AccessType.READ) !in granted) return
            try {
                val value = store.aggregateData(builder.setLocalTimeFilter(today).build()).dataList.lastOrNull()?.value ?: return
                val n = number(value).toDouble()
                if (n.isFinite()) result.add(HealthReading(label, n, unit, now.toEpochMilli(), total = true))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        total(DataTypes.STEPS, DataType.StepsType.TOTAL.requestBuilder, "오늘 걸음", "걸음") { it }
        total(DataTypes.ACTIVITY_SUMMARY, DataType.ActivitySummaryType.TOTAL_DISTANCE.requestBuilder, "오늘 이동 거리", "m") { it }
        total(DataTypes.ACTIVITY_SUMMARY, DataType.ActivitySummaryType.TOTAL_ACTIVE_TIME.requestBuilder, "오늘 활동 시간", "분") { it.toMinutes() }
        total(DataTypes.ACTIVITY_SUMMARY, DataType.ActivitySummaryType.TOTAL_ACTIVE_CALORIES_BURNED.requestBuilder, "오늘 활동 소모 열량", "kcal") { it }
        read(DataTypes.SLEEP, { DataTypes.SLEEP.readDataRequestBuilder.recent() }) { point, at ->
            add("최근 수면 기록", point.getValue(DataType.SleepType.DURATION)?.toMinutes(), "분", at)
            add("수면 점수", point.getValue(DataType.SleepType.SLEEP_SCORE), "점", at)
        }
        read(DataTypes.EXERCISE, { DataTypes.EXERCISE.readDataRequestBuilder.recent() }) { point, at ->
            val sessions = point.getValue(DataType.ExerciseType.SESSIONS).orEmpty()
            if (sessions.isNotEmpty()) add("최근 운동 시간", sessions.sumOf { it.duration.toMinutes() }, "분", at)
        }
        scalar(DataTypes.HEART_RATE, DataTypes.HEART_RATE.readDataRequestBuilder, DataType.HeartRateType.HEART_RATE, "심박 기록", "bpm")
        scalar(DataTypes.BLOOD_OXYGEN, DataTypes.BLOOD_OXYGEN.readDataRequestBuilder, DataType.BloodOxygenType.OXYGEN_SATURATION, "산소포화도 기록", "%")
        scalar(DataTypes.FLOORS_CLIMBED, DataTypes.FLOORS_CLIMBED.readDataRequestBuilder, DataType.FloorsClimbedType.FLOOR, "최근 층수 기록", "층")
        scalar(DataTypes.SKIN_TEMPERATURE, DataTypes.SKIN_TEMPERATURE.readDataRequestBuilder, DataType.SkinTemperatureType.SKIN_TEMPERATURE, "피부 온도", "°C")
        scalar(DataTypes.BODY_TEMPERATURE, DataTypes.BODY_TEMPERATURE.readDataRequestBuilder, DataType.BodyTemperatureType.BODY_TEMPERATURE, "체온 기록", "°C")
        scalar(DataTypes.WATER_INTAKE, DataTypes.WATER_INTAKE.readDataRequestBuilder, DataType.WaterIntakeType.AMOUNT, "최근 물 섭취 기록", "mL")
        scalar(DataTypes.BLOOD_GLUCOSE, DataTypes.BLOOD_GLUCOSE.readDataRequestBuilder, DataType.BloodGlucoseType.GLUCOSE_LEVEL, "혈당 기록", "mmol/L")
        read(DataTypes.NUTRITION, { DataTypes.NUTRITION.readDataRequestBuilder.recent() }) { point, at ->
            add("최근 식사 에너지", point.getValue(DataType.NutritionType.CALORIES), "kcal", at)
            add("탄수화물", point.getValue(DataType.NutritionType.CARBOHYDRATE), "g", at)
            add("단백질", point.getValue(DataType.NutritionType.PROTEIN), "g", at)
            add("지방", point.getValue(DataType.NutritionType.TOTAL_FAT), "g", at)
        }
        read(DataTypes.BODY_COMPOSITION, { DataTypes.BODY_COMPOSITION.readDataRequestBuilder.recent() }) { point, at ->
            add("체중", point.getValue(DataType.BodyCompositionType.WEIGHT), "kg", at)
            add("체지방률", point.getValue(DataType.BodyCompositionType.BODY_FAT), "%", at)
            add("골격근량", point.getValue(DataType.BodyCompositionType.SKELETAL_MUSCLE_MASS), "kg", at)
        }
        read(DataTypes.BLOOD_PRESSURE, { DataTypes.BLOOD_PRESSURE.readDataRequestBuilder.recent() }) { point, at ->
            add("수축기 혈압", point.getValue(DataType.BloodPressureType.SYSTOLIC), "mmHg", at)
            add("이완기 혈압", point.getValue(DataType.BloodPressureType.DIASTOLIC), "mmHg", at)
        }
        read(DataTypes.ENERGY_SCORE, {
            val day = now.atZone(ZoneId.systemDefault()).toLocalDate()
            DataTypes.ENERGY_SCORE.readDataRequestBuilder.setLocalDateFilter(LocalDateFilter.of(day.minusDays(1), day))
                .setOrdering(Ordering.DESC).setLimit(1).build()
        }) { point, at -> add("에너지 점수", point.getValue(DataType.EnergyScoreType.ENERGY_SCORE), "점", at) }
        return result
    }
}
