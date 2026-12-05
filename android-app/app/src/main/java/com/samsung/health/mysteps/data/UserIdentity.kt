package com.samsung.health.mysteps.data

import android.content.Context
import com.google.gson.Gson
import com.samsung.health.mysteps.data.model.ChatMessage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.samsung.health.mysteps.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserIdentity @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("wellness_privacy", Context.MODE_PRIVATE)
    private val lock = Mutex()

    init {
        val installation = java.io.File(context.noBackupFilesDir, "local-consent-v1")
        if (!installation.exists()) {
            preferences.edit().remove("sharing_allowed").commit()
            installation.createNewFile()
        }
    }

    val consentVersion: String?
        get() = preferences.getString("consent_version", null)

    fun acceptDisclosure(version: String) {
        require(version.isNotBlank())
        preferences.edit().putString("consent_version", version).putBoolean("sharing_allowed", true).apply()
    }

    var sharingAllowed: Boolean
        get() = preferences.getBoolean("sharing_allowed", false) && (BuildConfig.WELLNESS_DEMO || consentVersion != null)
        set(value) {
            val edit = preferences.edit().putBoolean("sharing_allowed", value)
            if (!value) edit.remove("chat_recent").remove("chat_session")
            edit.apply()
        }

    fun chatSession(): String = preferences.getString("chat_session", null) ?: "session_${UUID.randomUUID()}".also {
        preferences.edit().putString("chat_session", it).apply()
    }
    fun recentChat(): List<ChatMessage> {
        if (!sharingAllowed && !BuildConfig.WELLNESS_DEMO) return emptyList()
        return runCatching { Gson().fromJson(preferences.getString("chat_recent", "[]"), Array<ChatMessage>::class.java)
            .orEmpty().filter { !it.text.isNullOrBlank() }.takeLast(40) }.getOrDefault(emptyList())
    }
    fun rememberChat(messages: List<ChatMessage>) {
        if (sharingAllowed || BuildConfig.WELLNESS_DEMO) preferences.edit().putString("chat_recent", Gson().toJson(messages.takeLast(40))).apply()
    }

    suspend fun credentials(): Pair<String, String?> = lock.withLock {
        if (BuildConfig.WELLNESS_DEMO) {
            val id = preferences.getString("demo_uid", null) ?: "demo_${UUID.randomUUID()}".also {
                preferences.edit().putString("demo_uid", it).apply()
            }
            return@withLock id to null
        }
        check(sharingAllowed)
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: auth.signInAnonymously().await().user ?: error("Authentication failed")
        val token = user.getIdToken(false).await().token ?: error("Token unavailable")
        user.uid to "Bearer $token"
    }

    suspend fun eraseAccount(send: suspend (String, String?) -> Unit) = lock.withLock {
        if (BuildConfig.WELLNESS_DEMO) {
            preferences.getString("demo_uid", null)?.let { send(it, null) }
        } else {
            val auth = FirebaseAuth.getInstance()
            auth.currentUser?.let { user ->
                try {
                    val token = user.getIdToken(false).await().token ?: error("Token unavailable")
                    send(user.uid, "Bearer $token")
                } catch (e: FirebaseAuthInvalidUserException) {
                    if (e.errorCode != "ERROR_USER_NOT_FOUND") throw e
                }
            }
            auth.signOut()
        }
        check(preferences.edit().clear().commit())
    }
}
