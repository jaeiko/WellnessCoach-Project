package com.samsung.health.mysteps

import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import com.samsung.health.mysteps.presentation.MindActivity
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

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
