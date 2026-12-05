package com.samsung.health.mysteps.background

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.data.DailyCoachStore
import com.samsung.health.wellness.link.WatchPacket
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class HealthDataReceiver : WearableListenerService() {
    @Inject lateinit var store: DailyCoachStore
    override fun onMessageReceived(event: MessageEvent) {
        if (BuildConfig.WELLNESS_DEMO || event.path != WatchPacket.PATH || !store.settings.value.receiving) return
        val now = System.currentTimeMillis()
        val packet = WatchPacket.decode(event.data, now) ?: return
        if (store.accept(event.sourceNodeId, packet, now)) DailyCoachWorker.onActivity(this)
    }
}
