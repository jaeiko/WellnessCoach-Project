package com.samsung.health.mysteps

import android.content.Intent
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.samsung.health.mysteps.presentation.MindActivity
import java.time.LocalDate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class MindJournalTest {
    private fun js(scenario: ActivityScenario<MindActivity>, expression: String): String {
        val result = LinkedBlockingQueue<String>()
        scenario.onActivity { activity ->
            val parent = activity.findViewById<ViewGroup>(android.R.id.content)
            val web = parent.getChildAt(0) as WebView
            web.evaluateJavascript(expression) { result.offer(it) }
        }
        return result.poll(10, TimeUnit.SECONDS) ?: error("WebView did not reply")
    }
    private fun await(scenario: ActivityScenario<MindActivity>, condition: String) {
        val until = SystemClock.elapsedRealtime() + 60000
        while (SystemClock.elapsedRealtime() < until) {
            if (js(scenario, condition) == "true") return
            SystemClock.sleep(180)
        }
        fail("Condition never became true: $condition. Status: " + js(scenario,"document.querySelector('output')?.textContent"))
    }

    @Test fun offlineWriterCanSaveWithoutCloudConsent() {
        org.junit.Assume.assumeTrue(BuildConfig.WELLNESS_DEMO)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identity = context.getSharedPreferences("wellness_privacy", 0)
        val previous = identity.getBoolean("sharing_allowed", false)
        val uid = identity.getString("demo_uid", null)
        val day = LocalDate.now().minusDays(9).toString()
        val checkins = context.getSharedPreferences("local_checkins", 0)
        val oldEntry = checkins.getString("day:$day", null)
        val oldEnergy = checkins.getString(day, null)
        val intent = Intent(context, MindActivity::class.java).putExtra("date", day)
        identity.edit().putBoolean("sharing_allowed", false).commit()
        try {
            ActivityScenario.launch<MindActivity>(intent).use { scenario ->
                await(scenario, "document.querySelector('#date')?.value==='$day'")
                js(scenario, "el('diary').value='오늘은 피곤하지 않았다.';el('draft').click()")
                await(scenario, "el('status').textContent.includes('동의')")
                js(scenario, "el('save').click()")
                await(scenario, "el('status').textContent==='저장했어요.'")
                scenario.recreate()
                await(scenario, "document.querySelector('#diary')?.value==='오늘은 피곤하지 않았다.'")
                assertEquals(uid, identity.getString("demo_uid", null))
            }
        } finally {
            identity.edit().putBoolean("sharing_allowed", previous).commit()
            checkins.edit().putString("day:$day", oldEntry).putString(day, oldEnergy).commit()
        }
    }

    @Test fun finishedHabitReportsOnlyMarkedDaysAndWaitsBeforeRepeating() {
        org.junit.Assume.assumeTrue(BuildConfig.WELLNESS_DEMO)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("mind_journal", 0)
        val previous = prefs.getString("habits", null)
        val start = LocalDate.now().minusDays(8)
        val days = JSONArray(listOf(start, start.plusDays(2), start.plusDays(5)).map { it.toString() })
        val habit = JSONObject().put("title", "점심 뒤 산책").put("start", start.toString())
            .put("days", days).put("closed", false)
        prefs.edit().putString("habits", JSONArray().put(habit).toString()).commit()
        try {
            ActivityScenario.launch(MindActivity::class.java).use { scenario ->
                await(scenario, "!!document.querySelector('#date')?.value")
                js(scenario, "document.querySelector('[data-tab=week]').click()")
                await(scenario, "el('activeHabit').textContent.includes('3/7일 실천') && el('markHabit').disabled")
                js(scenario, "el('finishHabit').click()")
                await(scenario, "!el('repeatHabit').hidden && el('pastHabits').textContent.includes('3/7일 완료')")
                assertEquals(1, JSONArray(prefs.getString("habits", "[]")).length())
                js(scenario, "el('repeatHabit').click()")
                await(scenario, "el('activeHabit').textContent.includes('0/7일 실천')")
                assertEquals(2, JSONArray(prefs.getString("habits", "[]")).length())
            }
        } finally {
            prefs.edit().putString("habits", previous).commit()
        }
    }

    @Test fun confirmedDeletionWorksAfterSharingIsOff() {
        val registry = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        org.junit.Assume.assumeTrue(BuildConfig.WELLNESS_DEMO &&
            androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("wellnessDemoServer") == "true")
        val context = registry.targetContext
        val prefs = context.getSharedPreferences("local_checkins", 0)
        val identity = context.getSharedPreferences("wellness_privacy", 0)
        val scenario = ActivityScenario.launch(MindActivity::class.java)
        try {
            await(scenario, "!!document.querySelector('#date')?.value")
            js(scenario, "el('diary').value='지울 기록';el('save').click()")
            await(scenario, "el('status').textContent==='저장했어요.'")
            js(scenario, "if(!el('consent').checked)el('consent').click();document.querySelector('[data-tab=care]').click();el('loadSlots').click()")
            await(scenario, "el('slots').textContent.includes('예약')")
            js(scenario, "el('consent').click();el('accountSettings').click();el('cancelErasure').click()")
            assertTrue(prefs.all.keys.any { it.startsWith("day:") })
            js(scenario, "el('accountSettings').click();el('confirmErasure').click()")
            val deadline = SystemClock.elapsedRealtime() + 60000
            while ((prefs.all.isNotEmpty() || identity.contains("demo_uid")) && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(200)
            }
            assertTrue(prefs.all.isEmpty())
            assertFalse(identity.contains("demo_uid"))
        } finally { scenario.close() }
    }

    @Test fun sendsVoiceTextCreatesDraftAndBooksDemoSlot() {
        val arguments = androidx.test.platform.app.InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(BuildConfig.WELLNESS_DEMO && arguments.getString("wellnessDemoServer") == "true")
        val scenario = ActivityScenario.launch(MindActivity::class.java)
        try {
            await(scenario, "!!document.querySelector('#date')?.value")
            js(scenario, "if(!el('consent').checked)el('consent').click();document.querySelector('[data-tab=voice]').click()")
            await(scenario, "el('voice').hidden===false")
            js(scenario, "el('utterance').value='오늘은 슬프지 않았다.';el('sendVoice').click()")
            await(scenario, "el('turns').textContent.includes('AI ·')")
            js(scenario, "el('toDiary').click()")
            await(scenario, "el('diary').value.includes('오늘은 슬프지 않았다.')")
            js(scenario, "el('draft').click()")
            await(scenario, "el('status').textContent.includes('데모 초안')")
            js(scenario, "document.querySelector('[data-tab=care]').click();el('loadSlots').click()")
            await(scenario, "el('slots').textContent.includes('이 시간 예약')")
            js(scenario, "el('note').value='테스트 메모';el('slots').querySelector('button').click()")
            await(scenario, "el('previewNote').textContent.includes('테스트 메모')")
            js(scenario, "el('bookSlot').click()")
            await(scenario, "el('slots').textContent.includes('내 예약')")
            js(scenario, "el('slots').querySelector('button').click()")
            await(scenario, "el('status').textContent.includes('연습 예약')")
            js(scenario, "el('slots').querySelectorAll('button')[1].click()")
            await(scenario, "el('status').textContent.includes('예약을 취소')")
        } finally { scenario.close() }
    }

    @Test fun savesJournalLocallyAndRestoresItInReview() {
        val scenario = ActivityScenario.launch(MindActivity::class.java)
        try {
            await(scenario,"!!document.querySelector('#date')?.value")
            js(scenario,"el('diary').value='산책 후의 하루';el('tags').value='산책';el('energy').value='가뿐해요';el('save').click()")
            await(scenario,"el('status').textContent==='저장했어요.'")
            scenario.recreate()
            await(scenario,"document.querySelector('#diary')?.value==='산책 후의 하루'")
            js(scenario,"document.querySelector('[data-tab=week]').click()")
            await(scenario,"document.querySelector('#pattern')?.textContent.includes('산책')")
            js(scenario,"document.querySelector('[data-tab=journal]').click()")
            js(scenario,"el('delete').click()")
            await(scenario,"el('delete').textContent==='삭제 확인'")
            js(scenario,"el('delete').click()")
            await(scenario,"el('status').textContent==='삭제했어요.'")
        } finally { scenario.close() }
    }
}
