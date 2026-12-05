// TheApp.kt

package com.samsung.health.mysteps

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import dagger.hilt.android.HiltAndroidApp
import com.samsung.health.mysteps.background.HealthDataSyncWorker
import javax.inject.Inject
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager


@HiltAndroidApp
class TheApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    // Hilt Worker를 위한 Configuration 제공
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()

        // The separate opt-in daily coach schedules work only after the user enables it.
        WorkManager.getInstance(applicationContext).cancelUniqueWork(HealthDataSyncWorker.WORK_NAME)
        if (!BuildConfig.WELLNESS_DEMO) {
            FirebaseApp.initializeApp(this)
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance()
            )
        }
    }

}
