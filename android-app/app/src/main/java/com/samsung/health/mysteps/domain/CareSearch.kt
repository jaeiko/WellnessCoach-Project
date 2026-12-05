package com.samsung.health.mysteps.domain

import java.net.URLEncoder

/** Only the explicitly selected specialty and area are sent to the map provider. */
object CareSearch {
    val categories = listOf("병원", "내과", "가정의학과", "정형외과", "이비인후과", "안과", "피부과", "소아청소년과", "산부인과", "치과", "정신건강의학과", "보건소", "건강센터", "헬스장")
    fun categoryFor(text: String) = categories.drop(1).firstOrNull { it in text } ?: "병원"
    fun requested(text: String): Boolean {
        if (listOf("말고", "싫", "찾지", "보여주지", "원하지", "필요 없", "필요없").any { it in text }) return false
        return categories.any { it in text } && listOf("근처", "주변", "가까운", "지도", "찾아", "어디").any { it in text }
    }
    fun includesHealthQuestion(text: String) = listOf("조언", "컨디션", "피곤", "수면", "어지", "아파", "아픈", "통증", "증상",
        "숨이", "가슴", "다쳤", "피가", "어떻게 쉬", "어떻게 보낼", "분석").any { it in text }

    fun mapUrl(category: String, area: String): String {
        val place = category.takeIf { it in categories } ?: "병원"
        val region = area.trim().take(60)
        val query = if (region.isEmpty()) "내 근처 $place" else "$region $place"
        return "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(query, "UTF-8")
    }
}
