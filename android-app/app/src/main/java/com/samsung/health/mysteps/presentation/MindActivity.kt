package com.samsung.health.mysteps.presentation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.data.UserIdentity
import com.samsung.health.mysteps.data.DailyCoachStore
import com.samsung.health.mysteps.background.DailyCoachWorker
import com.samsung.health.mysteps.domain.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class MindActivity : ComponentActivity() {
    @Inject lateinit var identity: UserIdentity
    @Inject lateinit var dailyStore: DailyCoachStore
    @Inject lateinit var history: HealthHistory
    private var healthReturn: CompletableDeferred<Unit>? = null
    private val healthScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { healthReturn?.complete(Unit) }
    private lateinit var web: WebView
    private val journal by lazy { getSharedPreferences("mind_journal", Context.MODE_PRIVATE) }
    private val checkins by lazy { getSharedPreferences("local_checkins", Context.MODE_PRIVATE) }
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    private var mic: CompletableDeferred<Boolean>? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { mic?.complete(it) }
    private val input by lazy { ConversationAudio(this) }
    private var speech: TextToSpeech? = null
    private var speechReady = false
    private val storageLock = Mutex()
    private var erasing = false
    private val origin = "https://appassets.androidplatform.net/"
    private val documents = mapOf("index.html" to "text/html", "wellness.css" to "text/css", "wellness.js" to "application/javascript", "conversation.js" to "application/javascript", "brand.webp" to "image/webp")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speech = TextToSpeech(this) { speechReady = it == TextToSpeech.SUCCESS }
        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val file = request.url.toString().removePrefix(origin)
                val mime = documents[file]
                return if (mime != null && request.url.toString() == origin + file)
                    WebResourceResponse(mime, "utf-8", assets.open(file))
                else WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
            }
        }
        web.addJavascriptInterface(Bridge(), "Wellness")
        setContentView(web)
        web.loadUrl(origin + "index.html")
    }

    private inner class Bridge {
        @JavascriptInterface fun postMessage(raw: String) {
            lifecycleScope.launch {
                val msg = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
                val id = msg.getInt("id")
                try {
                    val value = handle(msg.getString("action"), msg.getJSONObject("data"))
                    web.evaluateJavascript("wellnessReply($id,${value ?: "null"},null)", null)
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) {
                    val error = JSONObject.quote(if (e is MindError) e.message else "요청을 완료하지 못했어요. 연결과 권한을 확인해주세요.")
                    web.evaluateJavascript("wellnessReply($id,null,$error)", null)
                }
            }
        }
    }

    private suspend fun handle(action: String, data: JSONObject): Any? {
        if (erasing) throw MindError("계정 삭제를 처리하고 있어요.")
        when (action) {
            "eraseAccount" -> {
                erasing = true
                dailyStore.clear()
                DailyCoachWorker.schedule(this, false)
                try {
                    identity.eraseAccount { user, token ->
                        val response = post("account/delete", JSONObject().put("userId", user), token)
                        check(response.optBoolean("deleted"))
                    }
                    storageLock.withLock {
                        withContext(Dispatchers.IO) {
                            check(journal.edit().clear().commit())
                            check(checkins.edit().clear().commit())
                        }
                    }
                    startActivity(Intent(this, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                } catch (e: Exception) {
                    erasing = false
                    throw e
                }
            }
            "bootstrap" -> {
                val entries = JSONObject()
                checkins.all.filterKeys { it.startsWith("day:") }.forEach { (key, raw) ->
                    val day = key.removePrefix("day:")
                    val entry = JSONObject(raw as String)
                    entry.put("energy", checkins.getString(day, "") ?: "")
                    entries.put(day, entry)
                }
                return JSONObject().put("entries", entries).put("habits", JSONArray(journal.getString("habits", "[]")))
                    .put("date", intent.getStringExtra("date") ?: LocalDate.now().toString())
                    .put("reviewSharing", intent.getBooleanExtra("reviewSharing", false))
                    .put("privacy", intent.getBooleanExtra("privacy", false))
                    .put("consent", identity.sharingAllowed).put("demo", BuildConfig.WELLNESS_DEMO)
            }
            "close" -> finish()
            "week" -> return week(LocalDate.parse(data.getString("end")))
            "health" -> if (!BuildConfig.WELLNESS_DEMO && healthReturn == null) {
                val back = CompletableDeferred<Unit>()
                healthReturn = back
                try { healthScreen.launch(Intent(this, HealthConnectionActivity::class.java)); back.await() }
                finally { healthReturn = null }
            }
            "saveDay" -> {
                val day = LocalDate.parse(data.getString("date")).toString()
                val entry = data.optJSONObject("entry")
                val editor = checkins.edit()
                if (entry == null) editor.remove("day:$day") else editor.putString("day:$day", entry.toString())
                val energy = entry?.optString("energy").orEmpty()
                if (energy.isEmpty()) editor.remove(day) else editor.putString(day, energy)
                storageLock.withLock {
                    if (erasing) throw MindError("계정 삭제를 처리하고 있어요.")
                    if (!withContext(Dispatchers.IO) { editor.commit() }) throw MindError("일기를 저장하지 못했어요. 다시 시도해주세요.")
                }
                val guide = dailyStore.settings.value
                if (day == LocalDate.now().toString() && guide.automatic && guide.checkins) DailyCoachWorker.onActivity(this)
            }
            "habits" -> journal.edit().putString("habits", data.getJSONArray("items").toString()).apply()
            "disclosure" -> return withContext(Dispatchers.IO) {
                val request = Request.Builder().url(BuildConfig.WELLNESS_API_URL + "privacy").get().build()
                client.newCall(request).execute().use {
                    if (!it.isSuccessful) throw MindError("데이터 처리 안내를 열지 못했어요.")
                    JSONObject(it.body?.string() ?: "{}")
                }
            }
            "consent" -> {
                if (data.getBoolean("allow") && !BuildConfig.WELLNESS_DEMO) identity.acceptDisclosure(data.getString("version"))
                else identity.sharingAllowed = data.getBoolean("allow")
            }
            "api" -> return api(data)
            "record" -> return JSONObject().put("text", dictate())
            "stopRecord" -> input.stopListening(data.optBoolean("cancel"))
            "silence" -> speech?.stop()
            "speak" -> if (speechReady) {
                speech?.language = Locale.KOREAN
                speech?.speak(data.getString("text"), TextToSpeech.QUEUE_FLUSH, null, "coach")
            }
            "open" -> {
                val uri = Uri.parse(data.getString("url"))
                require(uri.scheme == "https" && !uri.host.isNullOrBlank())
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
            else -> error("Unknown action")
        }
        return null
    }

    private suspend fun week(end: LocalDate): JSONArray {
        val demo = BuildConfig.WELLNESS_DEMO
        val access = if (demo) HistoryAccess() else history.access()
        val persona = intent.getStringExtra("persona")
        val rows = JSONArray()
        for (i in 6 downTo 0) {
            val day = end.minusDays(i.toLong())
            val record = if (access.any) history.day(day, access) else null
            val count = when {
                demo && persona == "신규 사용자" -> null
                demo && persona == "0걸음" -> 0L
                demo -> 4280L + day.dayOfMonth * 37L
                record != null -> record.steps.count
                else -> null
            }
            val sleep = when {
                demo && persona in listOf("신규 사용자", "수면 미기록") -> null
                demo -> 427
                record != null -> record.sleep?.totalSleepMinutes
                else -> null
            }
            rows.put(JSONObject().put("date", day.toString()).put("steps", count ?: JSONObject.NULL)
                .put("sleep", sleep ?: JSONObject.NULL).put("energy", checkins.getString(day.toString(), "")))
        }
        return rows
    }

    private suspend fun api(data: JSONObject): JSONObject {
        if (!identity.sharingAllowed) throw MindError("서버 전송 동의가 필요해요.")
        val route = data.getString("route")
        require(route in setOf("reflection", "appointments", "chat"))
        val (user, token) = identity.credentials()
        val payload = data.getJSONObject("payload").put("userId", user)
        return post(route, payload, token)
    }

    private suspend fun post(route: String, payload: JSONObject, token: String?): JSONObject {
        val request = Request.Builder().url(BuildConfig.WELLNESS_API_URL + route)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        if (token != null) request.header("Authorization", token)
        if (route != "account/delete") identity.consentVersion?.let { request.header("X-Wellness-Consent", it) }
        return withContext(Dispatchers.IO) {
            client.newCall(request.build()).execute().use {
                val result = JSONObject(it.body?.string() ?: "{}")
                if (it.code == 428) identity.sharingAllowed = false
                if (!it.isSuccessful) throw MindError(result.optString("detail", "요청을 완료하지 못했어요."))
                result
            }
        }
    }

    private suspend fun dictate(): String {
        if (mic != null) throw MindError("마이크를 준비하고 있어요.")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val granted = CompletableDeferred<Boolean>()
            mic = granted
            try { permission.launch(Manifest.permission.RECORD_AUDIO)
                if (!granted.await()) throw MindError("마이크 권한을 허용하거나 직접 입력해주세요.")
            } finally { mic = null }
        }
        return input.listen()
    }

    override fun onStop() {
        input.stop(); speech?.stop()
        super.onStop()
    }
    override fun onDestroy() {
        input.close(); web.removeJavascriptInterface("Wellness"); web.destroy(); speech?.shutdown()
        super.onDestroy()
    }
}

private class MindError(message: String) : Exception(message)
