package com.samsung.health.mysteps.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.JsonParser
import com.samsung.health.mysteps.background.DailyCoachWorker
import com.samsung.health.mysteps.domain.*
import com.samsung.health.wellness.link.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class DailySettings(val receiving: Boolean, val automatic: Boolean, val samsung: Boolean,
                        val goal: String, val suggestion: String, val pausedUntil: Long, val healthConnect: Boolean = false,
                        val startMinute: Int = 8 * 60, val endMinute: Int = 22 * 60,
                        val watch: Boolean = false, val checkins: Boolean = false, val careMap: Boolean = false,
                        val outcome: String = "", val lastFeedback: String = "", val chatHealth: Boolean = false, val suggestedAt: Long = 0L)

@Singleton
class DailyCoachStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("wear_daily", Context.MODE_PRIVATE)
    private val privacy = context.getSharedPreferences("wellness_privacy", Context.MODE_PRIVATE)
    private val checkins by lazy { context.getSharedPreferences("local_checkins", Context.MODE_PRIVATE) }
    private fun snapshot() = DailySettings(prefs.getBoolean("receive", false), prefs.getBoolean("auto", false),
        prefs.getBoolean("samsung", false), prefs.getString("goal", "").orEmpty(), prefs.getString("suggestion", "").orEmpty(),
        prefs.getLong("paused", 0), prefs.getBoolean("healthConnect", false), prefs.getInt("start", 8 * 60), prefs.getInt("end", 22 * 60),
        prefs.getBoolean("watch", prefs.getBoolean("receive", false)), prefs.getBoolean("checkins", false),
        prefs.getBoolean("careMap", false), prefs.getString("outcome", "").orEmpty(), prefs.getString("feedback", "").orEmpty(),
        prefs.getBoolean("chatHealth", false), prefs.getLong("suggestedAt", 0))
    private val _settings = MutableStateFlow(snapshot())
    val settings = _settings.asStateFlow()
    private val _packet = MutableStateFlow(prefs.getString("packet", null)?.let { WatchPacket.decode(it.toByteArray(), System.currentTimeMillis()) })
    val packet = _packet.asStateFlow()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if ((key == null || key == "sharing_allowed") && !privacy.getBoolean("sharing_allowed", false)) {
            automatic(false)
            DailyCoachWorker.schedule(context, false)
        }
    }
    init {
        privacy.registerOnSharedPreferenceChangeListener(listener)
        if (settings.value.automatic && !privacy.getBoolean("sharing_allowed", false)) {
            automatic(false)
            DailyCoachWorker.schedule(context, false)
        }
    }

    @Synchronized fun receive(value: Boolean, withWatch: Boolean = true) {
        if (!value) { clear(); return }
        if (settings.value.receiving) return
        prefs.edit().putBoolean("receive", true).putBoolean("watch", withWatch).apply()
        _settings.value = snapshot()
    }
    @Synchronized fun watch(enabled: Boolean) {
        val editor = prefs.edit().putBoolean("watch", enabled).putLong("generation", generation() + 1)
        if (!enabled) {
            editor.remove("packet").remove("node").remove("baseAt").remove("baseSteps").remove("baseMetric").remove("contact")
            _packet.value = null
        }
        editor.apply()
        _settings.value = snapshot()
    }
    @Synchronized fun chatHealth(enabled: Boolean) {
        prefs.edit().putBoolean("chatHealth", enabled && settings.value.receiving).putLong("generation", generation() + 1).apply()
        _settings.value = snapshot()
    }
    @Synchronized fun includeCheckins(enabled: Boolean) {
        prefs.edit().putBoolean("checkins", enabled).putLong("generation", generation() + 1).apply()
        _settings.value = snapshot()
    }

    fun personalContext(now: Long): String {
        if (!settings.value.receiving || !settings.value.checkins) return ""
        val day = DailyCoaching.day(now, ZoneId.systemDefault()).toString()
        val energy = checkins.getString(day, "")?.takeIf { it in setOf("피곤해요", "보통이에요", "가뿐해요") }
        val tags = runCatching {
            JsonParser.parseString(checkins.getString("day:$day", "{}")).asJsonObject["tags"]?.asJsonArray
                ?.mapNotNull { it.takeIf { v -> v.isJsonPrimitive && v.asJsonPrimitive.isString }?.asString?.trim()?.take(24) }
                ?.filter { it.isNotEmpty() }?.take(5)?.joinToString(", ")
        }.getOrNull()
        return listOfNotNull(energy?.let { "오늘 남긴 컨디션: $it" },
            tags?.takeIf { it.isNotBlank() }?.let { "오늘 남긴 활동: $it" }).joinToString("\n")
    }
    fun remindLater(): String {
        val guide = settings.value
        if (!guide.automatic || guide.suggestion.isBlank() || guide.outcome.isNotBlank()) return "다시 알려드릴 제안이 아직 없어요."
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel("daily_coach")?.importance == android.app.NotificationManager.IMPORTANCE_NONE)
            return "폰 설정에서 웰시코기 알림을 허용한 뒤 다시 요청해 주세요."
        com.samsung.health.mysteps.background.SuggestionReminder.schedule(context, guide.suggestedAt)
        return "약 30분 뒤에 이 제안을 다시 알려드릴게요."
    }

    @Synchronized fun respond(suggestion: String, done: Boolean) {
        val current = settings.value
        if (!current.automatic || current.suggestion != suggestion || suggestion.isBlank() || current.outcome.isNotEmpty()) return
        val response = if (done) "해봤어요" else "건너뛰었어요"
        prefs.edit().putString("outcome", response).putString("feedback", "지난 제안: ${suggestion.take(100)} / 사용자 응답: $response")
            .putLong("generation", generation() + 1).apply()
        _settings.value = snapshot()
    }
    @Synchronized fun automatic(value: Boolean) {
        prefs.edit().putBoolean("auto", value && settings.value.receiving)
            .putLong("generation", generation() + 1).remove("suggestion").remove("outcome").remove("feedback").remove("careMap").apply()
        _settings.value = snapshot()
    }
    @Synchronized fun samsung(value: Boolean) {
        prefs.edit().putBoolean("samsung", value).putLong("generation", generation() + 1).apply(); _settings.value = snapshot()
    }
    @Synchronized fun healthConnect(value: Boolean) {
        prefs.edit().putBoolean("healthConnect", value).putLong("generation", generation() + 1).apply()
        _settings.value = snapshot()
    }
    @Synchronized fun goal(value: String) {
        prefs.edit().putString("goal", value.trim().take(160)).putLong("generation", generation() + 1).apply()
        _settings.value = snapshot()
    }
    @Synchronized fun pauseUntil(time: Long) {
        prefs.edit().putLong("paused", time).putLong("generation", generation() + 1).apply(); _settings.value = snapshot()
    }
    @Synchronized fun window(start: Int, end: Int) {
        require(start in 0..1439 && end in 0..1439)
        prefs.edit().putInt("start", start).putInt("end", end).putLong("generation", generation() + 1).apply()
        _settings.value = snapshot()
    }
    fun generation() = prefs.getLong("generation", 0L)
    @Synchronized fun clear() {
        val next = generation() + 1
        prefs.edit().clear().putLong("generation", next).commit(); _packet.value = null; _settings.value = snapshot()
    }
    @Synchronized fun accept(node: String, next: WatchPacket, now: Long): Boolean {
        if (!settings.value.receiving || !settings.value.watch) return false
        val previous = _packet.value
        val sameNode = prefs.getString("node", "") == node
        if (!next.follows(previous, sameNode, now)) return false
        val editor = prefs.edit().putString("node", node).putString("packet", next.encode().toString(Charsets.UTF_8))
        val reset = !sameNode || previous?.session != next.session || next.stopped
        if (reset) editor.remove("baseAt").remove("baseSteps").remove("contact")
        val heart = next.readings.find { it.metric == WatchMetric.HEART && it.isLive(now) }
        if (heart != null) {
            val first = if (reset) 0 else prefs.getLong("contact", 0)
            val zone = ZoneId.systemDefault()
            if (first == 0L || DailyCoaching.day(first, zone) != heart.localDay(zone)) editor.putLong("contact", heart.at)
        }
        val step = stepReading(next.readings)
        if (step != null) {
            val baseAt = if (sameNode && previous?.session == next.session) prefs.getLong("baseAt", 0) else 0
            val zone = ZoneId.systemDefault()
            if (baseAt == 0L || prefs.getString("baseMetric", "") != step.metric.key || step.at - baseAt > 2 * DailyCoaching.HOUR || DailyCoaching.day(baseAt, zone) != step.localDay(zone)
                || step.value < prefs.getLong("baseSteps", 0)) {
                editor.putLong("baseAt", step.at).putLong("baseSteps", step.value.toLong()).putString("baseMetric", step.metric.key)
            }
        }
        editor.apply(); _packet.value = next
        return eligible(now) && wearEvents(now).any { it.id !in prefs.getStringSet("seen", emptySet()).orEmpty() }
    }
    fun readings(now: Long): List<WatchReading> {
        val current = packet.value ?: return emptyList()
        if (!settings.value.receiving || !settings.value.watch || current.stopped) return emptyList()
        val zone = ZoneId.systemDefault()
        return current.readings.filter { now - it.at in -5_000..WatchPacket.DAY_MS &&
                (!it.metric.isDaily || it.localDay(zone) == DailyCoaching.day(now, zone)) }
    }
    fun activityEvent(now: Long): CoachEvent? {
        val at = prefs.getLong("baseAt", 0)
        if (at == 0L) return null
        val latest = stepReading(readings(now)) ?: return null
        if (latest.metric.key != prefs.getString("baseMetric", "")) return null
        val base = WatchReading(latest.metric, prefs.getLong("baseSteps", 0).toDouble(), at)
        return DailyCoaching.activityEvent(base, latest, ZoneId.systemDefault(), now)
    }
    private fun stepReading(rows: List<WatchReading>) = rows.find { it.metric == WatchMetric.SESSION_STEPS }
        ?: rows.find { it.metric == WatchMetric.STEPS }
    fun wearEvents(now: Long) = listOfNotNull(activityEvent(now),
        DailyCoaching.everydayEvent(prefs.getLong("contact", 0), readings(now).find { it.metric == WatchMetric.HEART }, now, ZoneId.systemDefault()))
    fun eligible(now: Long): Boolean {
        val zone = ZoneId.systemDefault()
        val count = if (prefs.getString("day", "") == DailyCoaching.day(now, zone).toString()) prefs.getInt("count", 0) else 0
        val options = settings.value
        return options.automatic && DailyCoaching.eligible(now, zone, prefs.getLong("attempt", 0), count, options.pausedUntil,
            options.startMinute, options.endMinute)
    }
    /** Claim before network I/O so overlapping work or a process restart cannot send the same nudge twice. */
    @Synchronized fun claim(events: List<CoachEvent>, now: Long): CoachEvent? {
        if (!eligible(now)) return null
        val day = DailyCoaching.day(now, ZoneId.systemDefault()).toString()
        val sameDay = prefs.getString("day", "") == day
        val seen = if (sameDay) prefs.getStringSet("seen", emptySet()).orEmpty() else emptySet()
        val event = events.firstOrNull { it.id !in seen } ?: return null
        val editor = prefs.edit().putString("day", day).putInt("count", (if (sameDay) prefs.getInt("count", 0) else 0) + 1)
            .putStringSet("seen", seen + event.id).putLong("attempt", now)
        stepReading(readings(now))?.let { editor.putLong("baseAt", it.at).putLong("baseSteps", it.value.toLong()).putString("baseMetric", it.metric.key) }
        return if (editor.commit()) event else null
    }
    @Synchronized fun publish(text: String, generation: Long, now: Long, careMap: Boolean = false): Boolean {
        if (!settings.value.automatic || this.generation() != generation || now < settings.value.pausedUntil ||
            !DailyCoaching.inWindow(now, ZoneId.systemDefault(), settings.value.startMinute, settings.value.endMinute)) return false
        prefs.edit().putString("suggestion", text).putBoolean("careMap", careMap).putLong("suggestedAt", now).remove("outcome").apply(); _settings.value = snapshot()
        return true
    }
}
