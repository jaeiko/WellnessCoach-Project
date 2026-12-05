package com.samsung.health.mysteps.domain

object CoachCopy {
    private val marker = Regex("""(?m)^[ \t]*(?:[•●▪]|[-*](?=\s)|#{1,6}(?=\s))[ \t]*""")
    private val bold = Regex("""\*\*([^*\n]+)\*\*""")

    private val brief = Regex("""한\s*(?:줄|문장)|(?:시간|장소|이름|숫자|수치|결과|답변?)만|들어\s*(?:줘|주세요)""")
    private val preserveQuestion = Regex("""질문(?:을|으로)?\s*(?:써|만들|추천|작성)|자해|자살|죽고\s*싶|응급|119|숨을\s*못""")
    private val followUp = Regex("""([.!。…])\s+[^.!?。！？]*[?？]\s*$""")

    fun forQuestion(answer: String, question: String): String {
        val text = plain(answer)
        if (!brief.containsMatchIn(question) || preserveQuestion.containsMatchIn(question)) return text
        return text.replace(followUp, "$1").trim()
    }

    fun plain(text: String) = text.replace(marker, "").replace(bold, "$1").trim()
}
