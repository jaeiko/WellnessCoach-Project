package com.samsung.health.mysteps

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.samsung.health.mysteps.presentation.MainActivity
import org.junit.Rule
import org.junit.Test

/** Runs the actual demo app, including its Hilt ViewModel and local persistence. */
class PersonaUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun newUserShowsConnectionInsteadOfFakeZero() {
        compose.onNodeWithText("시나리오: 일반 기록").performClick()
        compose.onNodeWithText("신규 사용자").performClick()
        compose.onNodeWithText("내 기록부터 연결해요").assertIsDisplayed()
        compose.onNodeWithText("0 걸음").assertDoesNotExist()
    }
    @Test fun measuredZeroRemainsVisible() {
        compose.onNodeWithText("시나리오: 일반 기록").performClick()
        compose.onNodeWithText("0걸음").performClick()
        compose.onNodeWithText("0 걸음").assertIsDisplayed()
    }
    @Test fun missingSleepIsNotZeroHours() {
        compose.onNodeWithText("시나리오: 일반 기록").performClick()
        compose.onNodeWithText("수면 미기록").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("아직 기록이 없어요"))
        compose.onNodeWithText("아직 기록이 없어요").assertIsDisplayed()
        compose.onNodeWithText("0시간 0분").assertDoesNotExist()
    }
    @Test fun coachHasLabeledInputAndPrivacyTab() {
        compose.onNodeWithText("코치").performClick()
        compose.onNodeWithText("코치에게 메시지").performTextInput("안녕하세요")
        compose.onNodeWithContentDescription("메시지 전송").assertIsEnabled()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("코치에게 기록 보내기").assertIsDisplayed()
    }
}
