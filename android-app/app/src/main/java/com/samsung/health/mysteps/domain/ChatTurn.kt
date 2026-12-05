package com.samsung.health.mysteps.domain

import com.google.gson.Gson
import com.samsung.health.mysteps.data.api.DailyRequest

private val excludedDay = Regex("""(?:그저께|그제|어제|오늘)(?:의)?\s*(?:값|기록|수치|데이터)?(?:은|는|을|를)?\s*(?:쓰지\s*마|말고|빼고|제외|보지\s*마)""")
fun recordDayOffset(text: String): Long {
    val focus = text.replace(excludedDay, "")
    return when {
        "그저께" in focus || "그제" in focus -> 2
        "어제" in focus -> 1
        else -> 0
    }
}

/** Only these requests need the persistent survey or a server-side lookup tool. */
fun needsCoachTool(message: String) = "설문" in message || (listOf("뉴스", "날씨", "유튜브", "참고 자료", "참고자료").any { it in message } && listOf("건강","수면","운동","산책","미세먼지","식사","마음","영양","휴식").any { it in message }) ||
    Regex("""(?:(?:오늘|어제|내|건강|하루|활동|기록|데이터|전체|좀)(?:의|을|를)?\s*)*분석(?:\s*해\s*(?:줘요?|주세요|줄래요?)?)?[.!? ]*""").matches(withoutCallName(message))

fun conversationRequest(uid: String, question: String, style: String, history: List<Map<String,String>>,
                        records: Map<String,Any>?): DailyRequest {
    val context = buildString {
        appendLine(style)
        appendLine("지금 묻는 일부터 답해요. 정정한 내용은 앞선 말보다 우선해요. 건강을 묻지 않으면 측정값이나 설문을 언급하지 않아요.")
        if (records != null) appendLine("사용자가 이번 대화에 연결한 기록: " + Gson().toJson(records))
    }
    val prompt = context + "질문: " + question
    val listen = "들어줘" in question.replace(" ", "") || "들어주세요" in question.replace(" ", "")
    val kind = if (listen) "listen" else "reflect"
    return if (prompt.length <= 4000) DailyRequest(uid, prompt, history.takeLast(10), kind)
    else DailyRequest(uid, question, listOf(mapOf("role" to "user","text" to context.take(4000))) + history.takeLast(9), kind)
}
