package com.samsung.health.mysteps

import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.samsung.health.mysteps.data.api.ChatApiService
import com.samsung.health.mysteps.data.model.ChatRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.UUID
import java.util.concurrent.TimeUnit

class FirebasePersonaTest {
    @Test fun anonymousAndroidUserKeepsTheirSurveyWhenChangingRooms() {
        val enabled = InstrumentationRegistry.getArguments().getString("wellnessFirebaseEmulators") == "true"
        assumeTrue(BuildConfig.WELLNESS_DEMO && enabled)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val options = FirebaseOptions.Builder()
            .setProjectId("demo-wellness-local")
            .setApplicationId("1:1234567890:android:abcd1234")
            .setApiKey("AIza" + "a".repeat(35))
            .build()
        val app = FirebaseApp.initializeApp(context, options, "persona-" + UUID.randomUUID())
        val auth = FirebaseAuth.getInstance(app)
        auth.useEmulator("10.0.2.2", 9191)
        val base = "http://10.0.2.2:3018/"
        val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
        val chats = Retrofit.Builder().baseUrl(base).client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(ChatApiService::class.java)
        try {
            runBlocking {
                val user = requireNotNull(auth.signInAnonymously().await().user)
                var deleted = false
                try {
                    val bearer = "Bearer " + requireNotNull(user.getIdToken(false).await().token)
                    val first = ChatRequest(user.uid, "night", "기록 분석해줘", observationDate = "2026-12-03")
                    try {
                        chats.sendMessage(first)
                        fail("The live server must require the Firebase ID token")
                    } catch (e: HttpException) {
                        assertEquals(401, e.code())
                    }
                    assertTrue(chats.sendMessage(first, bearer).chatResponse.contains("어젯밤 얼마나"))
                    chats.sendMessage(first.copy(message = "설문 답변: 낮에 6시간 잤어요"), bearer)
                    val next = first.copy(sessionId = "morning", message = "설문 다시 보기")
                    assertTrue(chats.sendMessage(next, bearer).chatResponse.contains("낮에 6시간 잤어요"))

                    val request = Request.Builder().url(base + "account/delete")
                        .header("Authorization", bearer)
                        .post(JSONObject().put("userId", user.uid).toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(request).execute().use {
                        assertEquals(200, it.code)
                        assertTrue(JSONObject(requireNotNull(it.body).string()).getBoolean("deleted"))
                        deleted = true
                    }
                } finally {
                    if (!deleted) user.delete().await()
                }
            }
        } finally {
            auth.signOut()
            app.delete()
        }
    }
}
