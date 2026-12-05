package com.samsung.health.mysteps.domain

object CoachCopy {
    private val marker = Regex("""(?m)^[ \t]*(?:[•●▪]|[-*](?=\s)|#{1,6}(?=\s))[ \t]*""")
    private val bold = Regex("""\*\*([^*\n]+)\*\*""")

    fun plain(text: String) = text.replace(marker, "").replace(bold, "$1").trim()
}
