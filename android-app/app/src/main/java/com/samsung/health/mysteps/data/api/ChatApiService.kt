package com.samsung.health.mysteps.data.api

import com.samsung.health.mysteps.data.model.ChatRequest
import com.samsung.health.mysteps.data.model.ChatResponse
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Header

interface ChatApiService {
    @POST("chat")
    suspend fun sendMessage(@Body request: ChatRequest, @Header("Authorization") authorization: String? = null): ChatResponse
}