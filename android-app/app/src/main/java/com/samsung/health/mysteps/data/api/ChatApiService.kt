package com.samsung.health.mysteps.data.api

import com.samsung.health.mysteps.data.model.ChatRequest
import com.samsung.health.mysteps.data.model.ChatResponse
import retrofit2.http.GET
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Header

data class SharingDisclosure(val version: String, val provider: String, val geminiCache: Boolean, val policyUrl: String?)

interface ChatApiService {
    @GET("privacy")
    suspend fun disclosure(): SharingDisclosure

    @POST("chat")
    suspend fun sendMessage(@Body request: ChatRequest, @Header("Authorization") authorization: String? = null): ChatResponse
    @POST("reflection")
    suspend fun dailyCoach(@Body request: DailyRequest, @Header("Authorization") authorization: String?): DailyReply
}

data class DailyRequest(val userId: String, val text: String, val history: List<Map<String, String>> = emptyList(),
                        val kind: String = "reflect")
data class DailyReply(val text: String)
