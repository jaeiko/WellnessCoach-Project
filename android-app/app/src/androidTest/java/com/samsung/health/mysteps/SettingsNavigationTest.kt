package com.samsung.health.mysteps

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.samsung.health.mysteps.presentation.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeFalse

class SettingsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun chatOpensFirstAndMapActionStaysInTheConversation() {
        assumeFalse(BuildConfig.WELLNESS_DEMO)
        compose.onNodeWithText("통화").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("주변 병원 찾기").performClick()
        compose.onNodeWithText("주변 병원 지도").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("오늘은 어떻게 쉴까?")
        compose.onNodeWithContentDescription("메시지 전송").assertIsDisplayed()
        compose.onNodeWithText("주변 병원 지도").assertIsDisplayed()
    }

    @Test fun tasksAndRequestedSharingWorkWithoutAProviderConnection() {
        assumeFalse(BuildConfig.WELLNESS_DEMO)
        fun send(text: String) {
            compose.onNode(hasSetTextAction()).performTextReplacement(text)
            compose.onNodeWithContentDescription("메시지 전송").performClick()
        }
        send("할 일에 발표 준비 추가해줘")
        send("할 일 보여줘")
        compose.onNodeWithText("남은 할 일이에요.\n발표 준비").assertExists()
        send("방금 답변 공유해줘")
        compose.onNodeWithText("공유할 앱 선택").assertExists()
        send("할 일 완료: 발표 준비")
        send("내 할 일 보여줘")
        compose.onNodeWithText("남은 할 일이 없어요.").assertExists()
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
