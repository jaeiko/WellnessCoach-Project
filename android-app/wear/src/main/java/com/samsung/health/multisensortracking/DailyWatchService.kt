package com.samsung.health.multisensortracking

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.*
import android.os.*
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerCallback
import androidx.health.services.client.data.*
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import com.samsung.health.wellness.link.*
import java.time.Instant

/** User-started daily monitoring. It never creates or takes over an exercise. */
class DailyWatchService : Service(), SensorEventListener {
    companion object {
        const val STOP = "stop"
        const val PREFERENCES = "daily_link"
        const val REMOTE_LINK = "allow_remote"
        val heartPermission get() = if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS
        var active = false
            private set
        var status = "일상 연동이 꺼져 있어요."
            private set
        var latest: List<WatchReading> = emptyList()
            private set
        private var instance: DailyWatchService? = null
        @JvmStatic fun onOxygenMeasured(value: Int) {
            instance?.record(WatchMetric.OXYGEN, value.toDouble(), System.currentTimeMillis())
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val passive by lazy { HealthServices.getClient(this).passiveMonitoringClient }
    private val readings = mutableMapOf<WatchMetric, WatchReading>()
    private var session = 0L
    private var phone: String? = null
    private var phoneRemote = false
    private val linkSettings by lazy { getSharedPreferences(PREFERENCES, MODE_PRIVATE) }
    private var dirty = true
    private var discovering = false
    private var nextDiscovery = 0L
    private var lastSent = 0L
    private var passiveRegistered = false
    private var dailyStatus = ""
    private var initialStepCounter: Double? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            val now = SystemClock.elapsedRealtime()
            if (!discovering && now >= nextDiscovery) discoverPhone()
            if (phone != null && (dirty || now - lastSent >= 30_000)) {
                lastSent = now
                dirty = false
                send(false)
            }
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (active) return START_NOT_STICKY
        val heart = checkSelfPermission(heartPermission) == PackageManager.PERMISSION_GRANTED
        val activity = checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        if (!heart && !activity) { status = "심박 또는 신체 활동 권한이 필요해요."; stopSelf(); return START_NOT_STICKY }
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("daily", "일상 건강 연동", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, DailyWatchActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this, "daily").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("WellnessCoach 일상 연동 중").setContentText("워치에서 연동을 중지할 수 있어요.")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null, "중지", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
        else startForeground(1, notice)
        active = true
        instance = this
        session = System.currentTimeMillis()
        status = "휴대폰 연결과 측정값을 기다리는 중"
        if (heart) sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 0)
        }
        if (activity) {
            sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 0) }
        }
        registerPassiveData(heart, activity)
        handler.post(tick)
        return START_NOT_STICKY
    }

    private fun registerPassiveData(heart: Boolean, activity: Boolean) {
        val caps = runCatching { passive.getCapabilitiesAsync() }.getOrNull() ?: return
        caps.addListener({
            if (!active || instance !== this) return@addListener
            runCatching {
                val supported = caps.get().supportedDataTypesPassiveMonitoring
                val types = supported.filterTo(mutableSetOf()) { type ->
                    (heart && type == DataType.HEART_RATE_BPM) || (activity && type in setOf(
                        DataType.STEPS_DAILY, DataType.DISTANCE_DAILY, DataType.CALORIES_DAILY,
                        DataType.FLOORS_DAILY, DataType.ELEVATION_GAIN_DAILY))
                }
                if (types.isNotEmpty()) {
                    val config = PassiveListenerConfig.Builder().setDataTypes(types).build()
                    passive.setPassiveListenerCallback(config, mainExecutor, dailyCallback)
                    passiveRegistered = true
                }
            }.onFailure { dailyStatus = " · 일일 활동 데이터 대기 중" }
        }, mainExecutor)
    }

    private val dailyCallback = object : PassiveListenerCallback {
        override fun onRegistrationFailed(throwable: Throwable) { dailyStatus = " · 일일 활동 권한과 Health Services를 확인하세요" }
        override fun onPermissionLost() { dailyStatus = " · 신체 활동 권한을 다시 확인하세요" }
        override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
            val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
            dataPoints.getData(DataType.HEART_RATE_BPM).maxByOrNull { it.timeDurationFromBoot }?.let { sample ->
                val accuracy = (sample.accuracy as? HeartRateAccuracy)?.sensorStatus
                val at = sample.getTimeInstant(boot).toEpochMilli()
                if (accuracy in setOf(HeartRateAccuracy.SensorStatus.ACCURACY_LOW, HeartRateAccuracy.SensorStatus.ACCURACY_MEDIUM,
                        HeartRateAccuracy.SensorStatus.ACCURACY_HIGH))
                    record(WatchMetric.HEART, sample.value, at)
                else if (accuracy == HeartRateAccuracy.SensorStatus.NO_CONTACT || accuracy == HeartRateAccuracy.SensorStatus.UNRELIABLE)
                    clearHeart(at)
            }
            fun <T : Number> read(type: DeltaDataType<T, IntervalDataPoint<T>>, metric: WatchMetric) {
                dataPoints.getData(type).maxByOrNull { it.endDurationFromBoot }?.let {
                    record(metric, it.value.toDouble(), it.getEndInstant(boot).toEpochMilli())
                }
            }
            read(DataType.STEPS_DAILY, WatchMetric.STEPS)
            read(DataType.DISTANCE_DAILY, WatchMetric.DISTANCE)
            read(DataType.CALORIES_DAILY, WatchMetric.CALORIES)
            read(DataType.FLOORS_DAILY, WatchMetric.FLOORS)
            read(DataType.ELEVATION_GAIN_DAILY, WatchMetric.ELEVATION)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = event.values.firstOrNull()?.toDouble() ?: return
        val age = (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000L
        if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
            if (!value.isFinite() || value < 0) return
            val base = initialStepCounter
            if (base == null || value < base) initialStepCounter = value
            if (age in 0..45_000L) record(WatchMetric.SESSION_STEPS, value - initialStepCounter!!, System.currentTimeMillis() - age)
            return
        }
        if (event.sensor.type != Sensor.TYPE_HEART_RATE) return
        if (event.accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE || !WatchMetric.HEART.accepts(value)) {
            clearHeart(System.currentTimeMillis() - age)
            return
        }
        if (age in 0..45_000L) record(WatchMetric.HEART, value, System.currentTimeMillis() - age)
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_HEART_RATE && accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE)
            clearHeart(System.currentTimeMillis())
    }

    private var lastInvalidHeart = 0L
    private fun clearHeart(at: Long) {
        lastInvalidHeart = maxOf(lastInvalidHeart, at)
        val previous = readings[WatchMetric.HEART] ?: return
        if (previous.at <= at) { readings.remove(WatchMetric.HEART); latest = readings.values.toList(); dirty = true }
    }

    private fun record(metric: WatchMetric, value: Double, at: Long) {
        if (!active || instance !== this || !metric.accepts(value) || at < (readings[metric]?.at ?: 0L)) return
        if (metric == WatchMetric.HEART && at <= lastInvalidHeart) return
        readings[metric] = WatchReading(metric, value, at)
        latest = readings.values.toList()
        dirty = true
    }

    private fun discoverPhone() {
        discovering = true
        nextDiscovery = SystemClock.elapsedRealtime() + 20_000
        Wearable.getCapabilityClient(this).getCapability(WatchPacket.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .addOnCompleteListener { task ->
                discovering = false
                if (!active || instance !== this) return@addOnCompleteListener
                val nodes = if (task.isSuccessful) task.result.nodes else emptySet()
                val nearby = nodes.filter { it.isNearby }
                val selected = if (nearby.isNotEmpty()) nearby.singleOrNull()
                    else nodes.singleOrNull()?.takeIf { linkSettings.getBoolean(REMOTE_LINK, false) }
                if (selected?.id != phone) dirty = true
                phone = selected?.id
                phoneRemote = selected != null && !selected.isNearby
                status = when {
                    selected == null -> "페어링된 휴대폰의 WellnessCoach 연결 대기"
                    phoneRemote -> "휴대폰 앱 발견 · 원격 연동"
                    else -> "근처 휴대폰 앱 발견"
                } + dailyStatus
            }
    }

    private fun send(stopped: Boolean) {
        val node = phone ?: return
        if (phoneRemote && !linkSettings.getBoolean(REMOTE_LINK, false)) return
        val now = System.currentTimeMillis()
        val values = if (stopped) emptyList() else readings.values.filter { now - it.at in -5_000L..WatchPacket.DAY_MS }
        val packet = WatchPacket(session, now, stopped, values)
        Wearable.getMessageClient(this).sendMessage(node, WatchPacket.PATH, packet.encode()).addOnFailureListener {
            if (!stopped && active && instance === this && phone == node) {
                phone = null; dirty = true; nextDiscovery = 0; status = "휴대폰 재연결 대기"
            }
        }
    }

    override fun onDestroy() {
        if (instance === this) {
            send(true)
            active = false; instance = null
            handler.removeCallbacks(tick)
            sensors.unregisterListener(this)
            if (passiveRegistered) passive.clearPassiveListenerCallbackAsync()
            latest = emptyList(); status = "일상 연동이 꺼져 있어요."
        }
        super.onDestroy()
    }
}
