package com.samsung.health.mysteps

import androidx.compose.ui.test.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import androidx.compose.ui.graphics.asAndroidBitmap
import com.samsung.health.mysteps.presentation.ui.ThinkingCorgi
import com.samsung.health.mysteps.presentation.ui.theme.PhoneAppTheme
import androidx.compose.ui.test.junit4.createComposeRule
import com.samsung.health.mysteps.data.api.SharingDisclosure
import com.samsung.health.mysteps.presentation.ui.SharingConsentDialog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SharingConsentUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun healthSetupOnlyContinuesAfterReadPermission() {
        val granted = mutableStateOf(false)
        var finished = false
        compose.setContent {
            val activity = checkNotNull(androidx.activity.compose.LocalActivity.current)
            PhoneAppTheme(false) {
                com.samsung.health.mysteps.presentation.ui.FirstRun(activity, true, granted.value,
                    connect = { granted.value = true }, verified = {}, finish = { finished = it })
            }
        }
        compose.onNodeWithText("채팅 시작").assertDoesNotExist()
        compose.onNodeWithText("건강 앱 연결").performClick()
        compose.onNodeWithText("채팅 시작").performClick()
        compose.runOnIdle { assertTrue(finished) }
    }

    @Test fun thinkingFaceMovesOnlyWhileWaitingAndCanRemainStill() {
        val waiting = mutableStateOf(true)
        val motion = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent { PhoneAppTheme(false) { Surface { if (waiting.value) ThinkingCorgi(motion.value) } } }
        val face = compose.onNodeWithText("웰코가 생각 중이에요")
        compose.mainClock.advanceTimeBy(32)
        val frames = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "thinking-frames").apply { mkdirs() }
        val start = face.captureToImage().asAndroidBitmap()
        var changed = false
        repeat(16) { index ->
            val frame = face.captureToImage().asAndroidBitmap()
            changed = changed || !start.sameAs(frame)
            File(frames, "face-${index.toString().padStart(2, '0')}.png").outputStream().use {
                assertTrue(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            compose.mainClock.advanceTimeBy(128)
        }
        assertTrue(changed)
        compose.runOnUiThread { motion.value = false }
        compose.mainClock.advanceTimeBy(32)
        val still = face.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(480)
        assertTrue(still.sameAs(face.captureToImage().asAndroidBitmap()))
        compose.runOnUiThread { waiting.value = false }
        compose.mainClock.advanceTimeBy(32)
        face.assertDoesNotExist()
    }

    @Test fun retryDisplaysTheCurrentProcessorAndAcceptsOnlyItsVersion() {
        var accepted: String? = null
        var calls = 0
        compose.setContent {
            SharingConsentDialog(load = {
                if (++calls == 1) error("offline")
                SharingDisclosure("new-version", "Google Gemini", false, null)
            }, accept = { accepted = it }, close = {})
        }
        compose.onNodeWithText("다시 시도").performClick()
        compose.onNodeWithText("Google Gemini", substring = true).assertExists()
        compose.onNodeWithText("전송 허용").performClick()
        compose.runOnIdle { assertEquals("new-version", accepted) }
    }
}
