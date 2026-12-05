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

    suspend fun ask(question: String, history: List<Map<String, String>> = emptyList()): String {
        require(question.isNotBlank() && question.trim().length <= 1600)
        check(identity.sharingAllowed && settings.value.receiving)
        val version = store.generation()
        val query = question.trim()
        val instruction = "한국어로 질문에 직접 답하세요. 수치만 물으면 수치·단위와 필요한 측정 시각만 답하고 추가 질문이나 조언을 생략하세요."
        val context = checkNotNull(chatContext(3980 - query.length - instruction.length))
        val answer = send(version, "$instruction\n$context\n질문: $query",
            history.takeLast(6), false)
        check(version == store.generation() && identity.sharingAllowed)
        return answer
    }

    suspend fun checkIn(): String? {
        val version = store.generation()
        if (!identity.sharingAllowed || !store.eligible(System.currentTimeMillis())) return null
        val records = synced(background = true)
        val now = System.currentTimeMillis()
        if (!identity.sharingAllowed || version != store.generation()) return null
        val events = DailyCoaching.recordEvents(records, now) + store.wearEvents(now)
        val event = store.claim(events, now) ?: return null
        val context = contextText(store.readings(now), records, now)
        val text = send(version, "사용자가 일상 코칭을 켰어요. 관찰한 변화: ${event.reason}\n$context\n" +
            "사용자 목표와 기록을 함께 보고 지금 도움이 될 때에만 실천 가능한 한 가지를 짧게 제안해주세요. " +
            "불필요하거나 근거가 부족하면 보류하세요. JSON만 반환하세요. " +
            """{"action":"offer","text":"사용자에게 보일 제안"} 또는 {"action":"skip"}.""", emptyList(), true)
        val suggestion = parseOffer(text) ?: return null
        return suggestion.takeIf { identity.sharingAllowed && store.publish(it, version, System.currentTimeMillis()) }
    }

    private fun contextText(watch: List<WatchReading>, synced: List<HealthReading>, now: Long, budget: Int = 3200) = buildString {
        val zone = ZoneId.systemDefault()
        fun clock(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toOffsetDateTime()
        appendLine("일상 웰니스 코칭. 기록에서 질병·이상·치료 필요성을 판단하거나 약물 변경을 지시하지 마세요. 누락된 측정치는 추정하지 마세요.")
        appendLine("일일 누계와 개별 기록을 더하지 마세요. 과거·동기화 값은 현재 실시간 수치로 표현하지 마세요.")
        appendLine("현재 시각 ${clock(now)}. 사용자 목표: ${store.settings.value.goal.ifBlank { "미설정" }}")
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

    private suspend fun send(version: Long, text: String, history: List<Map<String,String>>, automatic: Boolean): String {
        val (uid, token) = identity.credentials()
        check(identity.sharingAllowed && store.settings.value.receiving && store.generation() == version)
        if (automatic) check(store.settings.value.automatic)
        require(text.length <= 4000)
        return api.dailyCoach(DailyRequest(uid, text, history), token).text
    }

    companion object {
        fun parseOffer(text: String): String? = runCatching {
            val raw = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj["action"].asString != "offer") return null
            obj["text"].takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()?.takeIf { it.length in 1..360 }
        }.getOrNull()
    }
}
