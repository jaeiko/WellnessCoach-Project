package com.samsung.health.mysteps

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.samsung.health.mysteps.data.api.SharingDisclosure
import com.samsung.health.mysteps.presentation.ui.SharingConsentDialog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SharingConsentUiTest {
    @get:Rule val compose = createComposeRule()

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
