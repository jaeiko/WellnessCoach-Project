package com.samsung.health.mysteps.data

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.samsung.health.mysteps.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserIdentity @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("wellness_privacy", Context.MODE_PRIVATE)
    var sharingAllowed: Boolean
        get() = preferences.getBoolean("sharing_allowed", false)
        set(value) { preferences.edit().putBoolean("sharing_allowed", value).apply() }
    private val demoId = preferences.getString("demo_uid", null) ?: "demo_${UUID.randomUUID()}".also {
        preferences.edit().putString("demo_uid", it).apply()
    }

    suspend fun credentials(): Pair<String, String?> {
        if (BuildConfig.WELLNESS_DEMO) return demoId to null
        check(sharingAllowed)
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: auth.signInAnonymously().await().user ?: error("Authentication failed")
        val token = user.getIdToken(false).await().token ?: error("Token unavailable")
        return user.uid to "Bearer $token"
    }
}
