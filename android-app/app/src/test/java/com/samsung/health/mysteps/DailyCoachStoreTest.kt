package com.samsung.health.mysteps

import android.content.Context
import android.content.SharedPreferences
import com.samsung.health.mysteps.data.DailyCoachStore
import com.samsung.health.mysteps.domain.DailyCoaching
import com.samsung.health.wellness.link.*
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class DailyCoachStoreTest {
    private val context = mockk<Context>()
    private val prefs = memoryPrefs()
    private val privacy = memoryPrefs()
    private val now = LocalDate.now().atTime(14, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    init {
        every { context.getSharedPreferences("wear_daily", Context.MODE_PRIVATE) } returns prefs
        every { context.getSharedPreferences("wellness_privacy", Context.MODE_PRIVATE) } returns privacy
        privacy.edit().putBoolean("sharing_allowed", true).commit()
    }

    private fun activity(at: Long, count: Double) = WatchPacket(now - DailyCoaching.HOUR, at, false,
        listOf(WatchReading(WatchMetric.SESSION_STEPS, count, at)))

    @Test fun receivingOptInDeduplicationAndEraseSurviveRestart() {
        val store = DailyCoachStore(context)
        val first = activity(now - 12 * 60_000, 0.0)
        assertFalse(store.accept("watch", first, first.sent))
        assertNull(store.packet.value)
        store.receive(true)
        store.automatic(true)
        store.accept("watch", first, first.sent)
        val later = activity(now, 600.0)
        assertTrue(store.accept("watch", WatchPacket.decode(later.encode(), now)!!, now))
        assertFalse(store.accept("other", later, now))
        assertEquals(600.0, store.readings(now).single().value, 0.0)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val claims = pool.invokeAll(List(2) { Callable { store.claim(store.wearEvents(now), now) } })
            assertEquals(1, claims.count { it.get() != null })
        } finally { pool.shutdown() }
        val version = store.generation()
        assertTrue(store.publish("잠깐 쉴까요?", version, now))
        val restored = DailyCoachStore(context)
        assertEquals("잠깐 쉴까요?", restored.settings.value.suggestion)
        assertNull(restored.claim(store.wearEvents(now), now))
        restored.receive(false)
        assertFalse(restored.publish("이미 끈 제안", version, now))
        val cleared = DailyCoachStore(context)
        assertTrue(cleared.readings(now).isEmpty())
        assertFalse(cleared.settings.value.automatic)
        assertTrue(cleared.settings.value.suggestion.isEmpty())
    }

    @Test fun freshWearAtRestCanTriggerWithoutAnyStepRecord() {
        val store = DailyCoachStore(context)
        store.receive(true); store.automatic(true)
        fun heart(at: Long) = WatchPacket(now - DailyCoaching.HOUR, at, false, listOf(WatchReading(WatchMetric.HEART, 74.0, at)))
        val start = now - 40 * 60_000
        assertFalse(store.accept("watch", heart(start), start))
        assertTrue(store.accept("watch", heart(now), now))
        assertTrue(store.wearEvents(now).single().id.startsWith("everyday-"))
        assertTrue(store.wearEvents(now + 60_000).isEmpty())
        store.accept("watch", WatchPacket(now - DailyCoaching.HOUR, now + 1, true, emptyList()), now + 1)
        assertTrue(store.readings(now + 1).isEmpty())
        assertFalse(store.accept("watch", heart(now + 2), now + 2))
    }

    @Test fun guideWorksWithoutWatchAndOnlySharesOptedInFields() {
        val day = DailyCoaching.day(now, ZoneId.systemDefault()).toString()
        val local = memoryPrefs()
        every { context.getSharedPreferences("local_checkins", Context.MODE_PRIVATE) } returns local
        local.edit().putString(day, "피곤해요").putString("day:$day",
            """{"tags":["야근","낮잠"],"text":"private diary body"}""").commit()
        val store = DailyCoachStore(context)
        store.receive(true, withWatch = false)
        store.automatic(true)
        assertFalse(store.accept("watch", activity(now, 600.0), now))
        assertTrue(store.readings(now).isEmpty())
        assertEquals("", store.personalContext(now))
        store.includeCheckins(true)
        assertTrue(store.personalContext(now).contains("야근, 낮잠"))
        assertFalse(store.personalContext(now).contains("private"))
        store.includeCheckins(false)
        assertEquals("", store.personalContext(now))
        val suggestion = "점심 뒤 잠깐 쉴까요?"
        assertTrue(store.publish(suggestion, store.generation(), now))
        store.respond(suggestion, false)
        store.respond(suggestion, true)
        assertEquals("건너뛰었어요", store.settings.value.outcome)
        assertTrue(store.settings.value.lastFeedback.contains(suggestion))
        store.automatic(false)
        assertEquals("", store.settings.value.lastFeedback)
    }

    @Test fun turningWatchOffDropsItsPacketAndLegacySettingsKeepTheirWatchChoice() {
        prefs.edit().putBoolean("receive", true).commit()
        val store = DailyCoachStore(context)
        assertTrue(store.settings.value.watch)
        store.accept("watch", activity(now, 30.0), now)
        assertNotNull(store.packet.value)
        store.watch(false)
        assertTrue(store.settings.value.receiving)
        assertNull(DailyCoachStore(context).packet.value)
        assertTrue(store.readings(now).isEmpty())
    }

    private fun memoryPrefs(): SharedPreferences {
        val data = mutableMapOf<String, Any?>()
        val prefs = mockk<SharedPreferences>(relaxed = true)
        every { prefs.getBoolean(any(), any()) } answers { data[firstArg()] as? Boolean ?: secondArg() }
        every { prefs.getInt(any(), any()) } answers { data[firstArg()] as? Int ?: secondArg() }
        every { prefs.getLong(any(), any()) } answers { data[firstArg()] as? Long ?: secondArg() }
        every { prefs.getString(any(), any()) } answers { data[firstArg()] as? String ?: secondArg() }
        @Suppress("UNCHECKED_CAST")
        every { prefs.getStringSet(any(), any()) } answers { data[firstArg()] as? Set<String> ?: secondArg() }
        every { prefs.edit() } answers {
            val edit = mockk<SharedPreferences.Editor>()
            val changes = mutableMapOf<String, Any?>()
            var clearing = false
            fun write() { if (clearing) data.clear(); data.putAll(changes) }
            every { edit.putBoolean(any(), any()) } answers { changes[firstArg()] = secondArg<Boolean>(); edit }
            every { edit.putInt(any(), any()) } answers { changes[firstArg()] = secondArg<Int>(); edit }
            every { edit.putLong(any(), any()) } answers { changes[firstArg()] = secondArg<Long>(); edit }
            every { edit.putString(any(), any()) } answers { changes[firstArg()] = secondArg<String?>(); edit }
            every { edit.putStringSet(any(), any()) } answers { changes[firstArg()] = secondArg<Set<String>?>(); edit }
            every { edit.remove(any()) } answers { changes[firstArg()] = null; edit }
            every { edit.clear() } answers { clearing = true; edit }
            every { edit.apply() } answers { write() }
            every { edit.commit() } answers { write(); true }
            edit
        }
        return prefs
    }
}
