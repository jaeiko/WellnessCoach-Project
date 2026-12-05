package com.samsung.health.mysteps

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.samsung.health.mysteps.presentation.MainActivity
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeFalse

class SettingsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun screenshot(name: String) {
        compose.waitForIdle()
        val runner = InstrumentationRegistry.getInstrumentation()
        val file = File(runner.targetContext.filesDir, "$name.png")
        val bitmap = requireNotNull(runner.uiAutomation.takeScreenshot())
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }

    @Test fun chatOpensFirstAndMapAndKeyboardFitThePhone() {
        assumeFalse(BuildConfig.WELLNESS_DEMO)
        compose.onNodeWithText("통화").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        screenshot("chat-home")
        compose.onNodeWithText("주변 병원 찾기").performClick()
        compose.onNodeWithText("주변 병원 지도").assertIsDisplayed()
        screenshot("chat-map")
        compose.onNode(hasSetTextAction()).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("오늘은 어떻게 쉴까?")
        compose.onNodeWithContentDescription("메시지 전송").assertIsDisplayed()
        compose.onNodeWithText("주변 병원 지도").assertIsDisplayed()
        screenshot("chat-keyboard")
    }

    @Test fun sharingOpensInsideSettingsAndCancelReturnsToTheSameSwitch() {
        assumeFalse(BuildConfig.WELLNESS_DEMO)
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("대화와 분석 기록 전송 허용").performClick()
        compose.onNodeWithText("코치에게 기록을 보낼까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("연결과 개인정보").assertIsDisplayed()
        compose.onNodeWithText("대화와 분석 기록 전송 허용").assertIsOff()
    }
}
