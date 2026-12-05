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
import com.samsung.health.mysteps.presentation.DailyCoachActivity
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
        return try {
            val version = store.generation()
            val suggestion = gateway.checkIn()
            if (suggestion != null && store.generation() == version && identity.sharingAllowed && store.settings.value.automatic) {
                val manager = applicationContext.getSystemService(NotificationManager::class.java)
                if (manager.areNotificationsEnabled()) {
                    manager.createNotificationChannel(NotificationChannel("daily_coach", "일상 코칭 제안", NotificationManager.IMPORTANCE_DEFAULT))
                    val show = PendingIntent.getActivity(applicationContext, 2, Intent(applicationContext, DailyCoachActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    manager.notify(82, Notification.Builder(applicationContext, "daily_coach").setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(show).setAutoCancel(true)
                        .setContentTitle("WellnessCoach").setContentText("일상 코치가 새 제안을 남겼어요.").build())
                }
            }
            Result.success()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { Result.failure() }
    }
    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (enabled) work.enqueueUniquePeriodicWork("daily-coach-records", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DailyCoachWorker>(30, TimeUnit.MINUTES).setConstraints(online).build())
            else {
                work.cancelUniqueWork("daily-coach-records")
                work.cancelUniqueWork("daily-coach-activity")
                context.getSystemService(NotificationManager::class.java).cancel(82)
            }
        }
        fun onActivity(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("daily-coach-activity", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<DailyCoachWorker>().setConstraints(online).build())
        }
    }
}
