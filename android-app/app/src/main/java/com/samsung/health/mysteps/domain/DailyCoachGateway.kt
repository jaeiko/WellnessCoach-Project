package com.samsung.health.mysteps.domain

import com.google.gson.JsonParser
import com.samsung.health.mysteps.data.DailyCoachStore
import com.samsung.health.mysteps.data.UserIdentity
import com.samsung.health.mysteps.data.api.*
import com.samsung.health.wellness.link.WatchReading
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

class DailyCoachGateway @Inject constructor(private val store: DailyCoachStore, private val identity: UserIdentity,
    private val samsung: SamsungDailyRecords, private val connect: HealthConnectRecords, private val api: ChatApiService) {
    val settings get() = store.settings

    val packet get() = store.packet
    fun watchDaySteps(date: java.time.LocalDate): Long? {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        return store.readings(now).firstOrNull { it.metric == com.samsung.health.wellness.link.WatchMetric.STEPS && it.localDay(zone) == date }?.value?.toLong()
    }
    fun setChatHealth(enabled: Boolean) = store.chatHealth(enabled)
    fun respond(text: String, done: Boolean) = store.respond(text, done)
    fun remindLater() = store.remindLater()
    fun pauseToday() {
        val zone = ZoneId.systemDefault()
        store.pauseUntil(java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    }

    suspend fun synced(background: Boolean = false): List<HealthReading> {
        val settings = store.settings.value
        if (!settings.receiving) return emptyList()
        suspend fun read(block: suspend () -> List<HealthReading>) =
            try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        val samsungRows = if (settings.samsung) read { samsung.latest() } else emptyList()
        val connectRows = if (settings.healthConnect) read { connect.latest(background) } else emptyList()
        return (samsungRows + connectRows).groupBy { it.label }.values.map { rows -> rows.maxBy { it.at } }
    }

    suspend fun chatContext(budget: Int = 3200): String? {
        val version = store.generation()
        if (!identity.sharingAllowed || !settings.value.receiving) return null
        val records = synced()
        val now = System.currentTimeMillis()
        return contextText(store.readings(now), records, now, budget)
            .takeIf { version == store.generation() && identity.sharingAllowed && settings.value.receiving }
    }

    suspend fun ask(question: String, history: List<Map<String, String>> = emptyList(), contextData: com.google.gson.JsonObject? = null): String {
        require(question.isNotBlank() && question.trim().length <= 1600)
        check(identity.sharingAllowed && settings.value.receiving)
        val version = store.generation()
        val query = question.trim()
        val instruction = identity.coachStyle + "\n앞선 대화의 대상과 가장 최근의 정정을 이어서 한국어로 답하세요. 기기에서 선택한 건강 실천과 공유를 처리하며, 직접 전송·결제·예약했다고 말하지 마세요. 건강을 묻지 않으면 수치나 설문을 언급하지 마세요. 수치만 물으면 수치·단위와 필요한 측정 시각만 답하고 추가 질문이나 조언을 생략하세요. 짧은 문장으로 말하고, 인사와 글머리 기호는 생략하세요."
        val context = checkNotNull(chatContext(3980 - query.length - instruction.length))
        val answer = send(version, "$instruction\n$context\n질문: $query",
            history.takeLast(10), false, contextData)
        check(version == store.generation() && identity.sharingAllowed)
        return answer
    }

    private fun alreadyPractisedToday() = identity.practice.value?.actedOn(java.time.LocalDate.now().toString()) == true

    suspend fun checkIn(): String? {
        val version = store.generation()
        if (!identity.sharingAllowed || alreadyPractisedToday() || !store.eligible(System.currentTimeMillis())) return null
        val records = synced(background = true)
        val now = System.currentTimeMillis()
        if (!identity.sharingAllowed || version != store.generation()) return null
        val personal = store.personalContext(now)
        val checkin = personal.takeIf { it.isNotBlank() }?.let {
            CoachEvent("checkin-${DailyCoaching.day(now, ZoneId.systemDefault())}-${it.hashCode()}", "사용자가 오늘의 컨디션이나 활동을 직접 남겼어요.")
        }
        val events = listOfNotNull(checkin) + DailyCoaching.recordEvents(records, now) + store.wearEvents(now)
        val event = store.claim(events, now) ?: return null
        val context = contextText(store.readings(now), records, now, personal = personal)
        val text = send(version, identity.coachStyle + "\n먼저 제안받기를 켠 사용자입니다. 이번 변화: ${event.reason}\n$context\n" +
            "목표, 가능한 시간, 직접 남긴 컨디션과 서로 다른 기록을 함께 살피세요. 일상에서 바로 할 수 있는 한 가지를 한두 문장의 일상적인 말로 제안하세요. 인사, 상투적인 공감, 끝맺음 질문과 글머리 기호는 빼세요. " +
            "건너뛴 행동은 반복하지 말고, 조언을 원치 않거나 도움이 될 근거가 없으면 보류하세요. " +
            "목표에 주변 병원을 찾고 싶다는 뜻이 있을 때만 nearby_care를 선택하세요. 실제 검색 결과를 꾸며내지 마세요. " +
            """JSON만 반환하세요. {"action":"offer","text":"짧은 제안","tool":"none"} 또는 {"action":"skip"}. 병원 지도 도구 값은 "nearby_care"입니다.""",
            emptyList(), true)
        val suggestion = parseDecision(text) ?: return null
        val map = suggestion.map && CareSearch.requested(settings.value.goal)
        return suggestion.text.takeIf { identity.sharingAllowed && !alreadyPractisedToday() && store.publish(it, version, System.currentTimeMillis(), map) }
    }

    private fun contextText(watch: List<WatchReading>, synced: List<HealthReading>, now: Long, budget: Int = 3200, personal: String = store.personalContext(now)) = buildString {
        val zone = ZoneId.systemDefault()
        fun clock(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toOffsetDateTime()
        appendLine("일상 웰니스 코칭. 기록에서 질병·이상·치료 필요성을 판단하거나 약물 변경을 지시하지 마세요. 누락된 측정치는 추정하지 마세요.")
        appendLine("일일 누계와 개별 기록을 더하지 마세요. 과거·동기화 값은 현재 실시간 수치로 표현하지 마세요.")
        appendLine("현재 시각 ${clock(now)}. 사용자 목표: ${store.settings.value.goal.ifBlank { "미설정" }}")
        if (personal.isNotBlank()) appendLine(personal)
        if (store.settings.value.suggestion.isNotBlank()) appendLine("최근 먼저 건넨 제안: ${store.settings.value.suggestion.take(160)}")
        if (store.settings.value.lastFeedback.isNotBlank()) appendLine(store.settings.value.lastFeedback)
        for (r in watch) {
            val kind = r.kind(now)
            appendLine("Wear OS $kind · ${r.metric.label} ${r.value} ${r.metric.unit} · ${clock(r.at)}")
        }
        for (r in synced.sortedByDescending { it.at }) {
            val timeLabel = if (r.total) "누계 조회 시각" else "기록 시각"
            val line = "${r.source} 동기화 기록 · ${r.label} ${r.value} ${r.unit} · $timeLabel ${clock(r.at)}"
            if (length + line.length + 1 > budget) { append("일부 기록 생략"); break }
            appendLine(line)
        }
        if (watch.isEmpty() && synced.isEmpty()) appendLine("공유할 측정값이 없어요.")
    }

    private suspend fun send(version: Long, text: String, history: List<Map<String,String>>, automatic: Boolean, context: com.google.gson.JsonObject? = null): String {
        val (uid, token) = identity.credentials()
        check(identity.sharingAllowed && store.settings.value.receiving && store.generation() == version)
        if (automatic) check(store.settings.value.automatic)
        require(text.length <= 4000)
        return api.dailyCoach(DailyRequest(uid, text, history, context=context), token).text
    }

    companion object {
        data class Suggestion(val text: String, val map: Boolean)
        fun parseOffer(text: String): String? = parseDecision(text)?.text
        fun parseDecision(text: String): Suggestion? = runCatching {
            val raw = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj["action"].asString != "offer") return null
            obj["text"].takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()?.takeIf { it.length in 1..360 }
                ?.let { Suggestion(CoachCopy.plain(it), obj["tool"]?.takeIf { v -> v.isJsonPrimitive }?.asString == "nearby_care") }
        }.getOrNull()
    }
}
