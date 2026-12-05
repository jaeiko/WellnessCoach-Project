package com.samsung.health.mysteps.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.data.DailyCoachStore
import com.samsung.health.mysteps.data.UserIdentity
import com.samsung.health.mysteps.domain.DailyCoachGateway
import com.samsung.health.mysteps.presentation.MainActivity
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

@HiltWorker
class DailyCoachWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters,
    private val gateway: DailyCoachGateway, private val store: DailyCoachStore, private val identity: UserIdentity
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (BuildConfig.WELLNESS_DEMO || !identity.sharingAllowed || !store.settings.value.automatic) return Result.success()
        val uid = identity.verifiedPhoneUid ?: return Result.success()
        if (!identity.healthSetupComplete(uid)) return Result.success()
        return try {
            val version = store.generation()
            val suggestion = gateway.checkIn()
            if (suggestion != null && store.generation() == version && identity.sharingAllowed && store.settings.value.automatic) {
                notifyChat(applicationContext, 82, "오늘의 제안이 도착했어요.")
            }
            Result.success()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { Result.failure() }
    }
    companion object {
        fun notifyChat(context: Context, id: Int, message: String) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(NotificationChannel("daily_coach", "내 건강 가이드", NotificationManager.IMPORTANCE_DEFAULT))
            val intent = Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN_CHAT)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val show = PendingIntent.getActivity(context, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            manager.notify(id, Notification.Builder(context, "daily_coach").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(show).setAutoCancel(true)
                .setContentTitle("웰시코기").setContentText(message).build())
        }

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (enabled) work.enqueueUniquePeriodicWork("daily-coach-records", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DailyCoachWorker>(30, TimeUnit.MINUTES).setConstraints(online).build())
            else {
                work.cancelUniqueWork("daily-coach-records")
                work.cancelUniqueWork("daily-coach-activity")
                work.cancelUniqueWork(SuggestionReminder.WORK)
                context.getSystemService(NotificationManager::class.java).cancel(83)
                context.getSystemService(NotificationManager::class.java).cancel(82)
            }
        }
        fun onActivity(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("daily-coach-activity", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<DailyCoachWorker>().setConstraints(online).build())
        }
    }
}

@HiltWorker
class SuggestionReminder @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters,
    private val store: DailyCoachStore, private val identity: UserIdentity) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val guide = store.settings.value
        if (identity.sharingAllowed && shouldDeliver(guide, inputData.getLong("suggestedAt", -1), System.currentTimeMillis()))
            DailyCoachWorker.notifyChat(applicationContext, 83, "다시 알려 달라고 한 제안이 있어요.")
        return Result.success()
    }
    companion object {
        const val WORK = "daily-coach-reminder"
        fun shouldDeliver(guide: com.samsung.health.mysteps.data.DailySettings, at: Long, now: Long) =
            guide.receiving && guide.automatic && guide.suggestedAt == at && guide.suggestion.isNotBlank() &&
                guide.outcome.isBlank() && guide.pausedUntil <= now
        fun schedule(context: Context, at: Long) {
            val request = OneTimeWorkRequestBuilder<SuggestionReminder>().setInitialDelay(30, TimeUnit.MINUTES)
                .setInputData(workDataOf("suggestedAt" to at)).build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
