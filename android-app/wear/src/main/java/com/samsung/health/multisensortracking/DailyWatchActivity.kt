package com.samsung.health.multisensortracking

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.view.Gravity
import android.widget.*
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

class DailyWatchActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var state: TextView
    private lateinit var toggle: Button
    private var permissionNotice = ""
    private val render = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val values = DailyWatchService.latest.filter {
                if (it.metric.isDaily) it.localDay(zone) == today else it.isLive(now)
            }.joinToString("\n") {
                "${it.metric.label} ${it.value.roundToInt()} ${it.metric.unit}"
            }
            state.text = listOf(DailyWatchService.status, permissionNotice, values).filter { it.isNotBlank() }.joinToString("\n")
            toggle.text = if (DailyWatchService.active) "일상 연동 중지" else "일상 연동 시작"
            handler.postDelayed(this, 1000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            val pad = (18 * resources.displayMetrics.density).roundToInt(); setPadding(pad, pad, pad, pad)
        }
        val markSize = (40 * resources.displayMetrics.density).roundToInt()
        column.addView(ImageView(this).apply { setImageResource(R.drawable.brand_mark) }, markSize, markSize)
        column.addView(TextView(this).apply { text = "웰시코기"; textSize = 19f; gravity = Gravity.CENTER })
        state = TextView(this).apply { gravity = Gravity.CENTER }
        column.addView(state)
        toggle = Button(this).apply {
            setOnClickListener {
                if (DailyWatchService.active) stopService(Intent(this@DailyWatchActivity, DailyWatchService::class.java))
                else requestMonitoring()
            }
        }
        column.addView(toggle)
        val settings = getSharedPreferences(DailyWatchService.PREFERENCES, MODE_PRIVATE)
        column.addView(CheckBox(this).apply {
            text = "폰이 멀 때도 Wi-Fi나 LTE로 연결"
            isChecked = settings.getBoolean(DailyWatchService.REMOTE_LINK, false)
            setOnCheckedChangeListener { _, enabled -> settings.edit().putBoolean(DailyWatchService.REMOTE_LINK, enabled).apply() }
        })
        column.addView(TextView(this).apply {
            text = "원격 연동 시 Google의 암호화된 중계를 통해 페어링된 폰으로 측정값을 보내요."
            gravity = Gravity.CENTER
        })
        column.addView(Button(this).apply { text = "산소포화도와 센서 상태"; setOnClickListener {
            startActivity(Intent(this@DailyWatchActivity, MainActivity::class.java))
        } })
        setContentView(ScrollView(this).apply { addView(column) })
    }
    private fun requestMonitoring() {
        val missing = listOf(DailyWatchService.heartPermission, Manifest.permission.ACTIVITY_RECOGNITION)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startMonitoring() else requestPermissions(missing.toTypedArray(), 4)
    }
    private fun startMonitoring() {
        permissionNotice = ""
        startForegroundService(Intent(this, DailyWatchService::class.java))
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 4) return
        if (listOf(DailyWatchService.heartPermission, Manifest.permission.ACTIVITY_RECOGNITION).any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            startMonitoring()
        else permissionNotice = "설정에서 심박 또는 신체 활동 권한을 허용해주세요."
    }
    override fun onStart() { super.onStart(); handler.post(render) }
    override fun onStop() { handler.removeCallbacks(render); super.onStop() }
}
