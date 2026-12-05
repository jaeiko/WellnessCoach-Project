package com.samsung.health.mysteps.presentation

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.error.*
import com.samsung.health.mysteps.domain.*
import com.samsung.health.mysteps.presentation.ui.theme.PhoneAppTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class HealthConnectionActivity : ComponentActivity() {
    @Inject lateinit var connect: HealthConnectRecords
    @Inject lateinit var history: HealthHistory
    @Inject lateinit var samsung: HealthDataStore
    private var access by mutableStateOf<HistoryAccess?>(null)
    private var notice by mutableStateOf("")
    private var revision by mutableIntStateOf(0)
    private var requesting by mutableStateOf(false)
    private val nativePermissions = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        requesting = false
        notice = if (it.intersect(HealthConnectRecords.dashboardPermissions).isEmpty()) "허용한 항목이 없어요. 권한 창이 뜨지 않으면 아래에서 헬스 커넥트 설정을 열어 주세요." else ""
        revision++
    }
    override fun onResume() { super.onResume(); revision++ }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PhoneAppTheme {
            val sdk = remember(revision) { connect.status() }
            LaunchedEffect(revision) { access = history.access() }
            Scaffold { padding -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("삼성 헬스 연결", style = MaterialTheme.typography.headlineMedium)
                Text(access?.summary ?: "권한을 확인하고 있어요.")
                Text("먼저 삼성 헬스 설정에서 헬스 커넥트(Health Connect)를 열고, 공유할 기록의 쓰기 권한을 켜 주세요. 그런 다음 여기에서 읽을 항목을 고르세요.")
                if (sdk == HealthConnectClient.SDK_AVAILABLE) {
                    Button(enabled = !requesting, onClick = {
                        requesting = true
                        try { nativePermissions.launch(HealthConnectRecords.dashboardPermissions) }
                        catch (_: ActivityNotFoundException) { requesting = false; notice = "권한 창을 열 수 없어요. 헬스 커넥트 설정에서 허용해 주세요." }
                    }) { Text("걸음과 수면 권한 선택") }
                    OutlinedButton(onClick = { open(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }) { Text("헬스 커넥트 설정 열기") }
                } else if (sdk == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
                    Button(onClick = { storePage("com.google.android.apps.healthdata") }) { Text("헬스 커넥트 설치 또는 업데이트") }
                } else Text("이 폰에서는 헬스 커넥트를 사용할 수 없어요. 아래에서 삼성 헬스에 직접 연결해 보세요.")
                OutlinedButton(onClick = {
                    val launch = packageManager.getLaunchIntentForPackage("com.sec.android.app.shealth")
                    if (launch == null) storePage("com.sec.android.app.shealth") else open(launch)
                }) { Text("삼성 헬스 열기") }
                HorizontalDivider()
                Text("삼성 헬스에 직접 연결", style = MaterialTheme.typography.titleMedium)
                Text("직접 연결을 지원하는 폰에서는 걸음 목표도 읽을 수 있어요.")
                TextButton(enabled = !requesting, onClick = ::requestSamsung) { Text("삼성 헬스 권한 선택") }
                if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary)
                Button(onClick = ::finish) { Text("돌아가기") }
            } }
        } }
    }
    private fun requestSamsung() { lifecycleScope.launch {
        requesting = true
        try {
            val grants = samsung.requestPermissions(Permissions.PERMISSIONS, this@HealthConnectionActivity)
            notice = if (grants.none { it == Permissions.STEPS || it == Permissions.SLEEP }) "걸음 또는 수면 읽기를 허용해 주세요." else ""
        } catch (e: CancellationException) { throw e }
        catch (e: ResolvablePlatformException) {
            if (e.hasResolution) runCatching { e.resolve(this@HealthConnectionActivity) }
                .onFailure { notice = "삼성 헬스를 열어 설치 상태와 초기 설정을 확인해 주세요." }
            else notice = "삼성 헬스를 열어 설치 상태와 초기 설정을 확인해 주세요."
        } catch (_: Exception) { notice = "삼성 헬스 직접 연결을 사용할 수 없어요. 위의 헬스 커넥트에서 연결해 주세요." }
        finally { requesting = false; revision++ }
    } }
    private fun open(intent: Intent) {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { notice = "이 화면을 열 수 없어요. 폰 설정에서 해당 앱을 확인해 주세요." }
    }
    private fun storePage(id: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")))
}
