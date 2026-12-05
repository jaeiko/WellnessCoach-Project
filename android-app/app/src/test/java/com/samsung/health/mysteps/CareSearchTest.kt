package com.samsung.health.mysteps

import com.samsung.health.mysteps.domain.CareSearch
import com.samsung.health.mysteps.domain.CoachCopy
import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class CareSearchTest {
    @Test fun userRequestsNearbyClinicsAndChoosesWhatGoesOnTheMap() {
        val message = "수면 4시간, 내 근처 내과를 찾아줘"
        assertTrue(CareSearch.requested(message))
        assertFalse(CareSearch.requested("지금은 근처 병원을 찾지 말아줘"))
        assertFalse(CareSearch.requested("병원에 다녀왔어"))
        assertEquals("내과", CareSearch.categoryFor(message))
        val link = URI(CareSearch.mapUrl(CareSearch.categoryFor(message), "수원역"))
        assertEquals("www.google.com", link.host)
        assertEquals("api=1&query=수원역 내과", URLDecoder.decode(link.rawQuery, "UTF-8"))
        assertEquals("api=1&query=내 근처 병원", URLDecoder.decode(URI(CareSearch.mapUrl(message, "")).rawQuery, "UTF-8"))
    }
    @Test fun aRequestedShortAnswerDoesNotEndInAnUnrelatedQuestion() {
        assertEquals("오후 4시예요.", CoachCopy.forQuestion("오후 4시예요. 기분은 어때요?", "시간만 한 줄로 말해줘"))
        assertEquals("곁에서 들을게요.", CoachCopy.forQuestion("곁에서 들을게요.\n\n마음은 어떤가요?", "그냥 들어줘"))
        assertEquals("만나서 반가워요. 어떤 일에 관심이 있나요?", CoachCopy.forQuestion("만나서 반가워요. 어떤 일에 관심이 있나요?", "첫 인사와 질문을 써줘"))
    }
    @Test fun proseFormattingPreservesNegativeNumbersAndTheAuthorsWords() {
        assertEquals("오늘 -3도예요.\n5분 쉬어요.", CoachCopy.plain("• 오늘 -3도예요.\n- **5분** 쉬어요."))
        assertEquals("-3.5", CoachCopy.plain("-3.5"))
    }
}
