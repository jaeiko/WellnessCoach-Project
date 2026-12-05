package com.samsung.health.mysteps.presentation

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.health.connect.client.PermissionController
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.health.mysteps.background.DailyCoachWorker
import com.samsung.health.mysteps.data.*
import com.samsung.health.mysteps.domain.*
import com.samsung.health.mysteps.presentation.ui.theme.PhoneAppTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@AndroidEntryPoint
class DailyCoachActivity : ComponentActivity() {
    @Inject lateinit var store: DailyCoachStore
    @Inject lateinit var api: com.samsung.health.mysteps.data.api.ChatApiService
    private var sharingReview by mutableStateOf(false)
    private var enablingAuto by mutableStateOf(false)
    @Inject lateinit var gateway: DailyCoachGateway
    @Inject lateinit var identity: UserIdentity
    @Inject lateinit var samsung: HealthDataStore
    @Inject lateinit var connect: HealthConnectRecords
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val healthPermissions = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (store.settings.value.receiving) store.healthConnect(granted.any { it in HealthConnectRecords.readPermissions })
        permittedRevision++
    }
    private val backgroundPermission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        permissionMessage = if (HealthConnectRecords.BACKGROUND in it) "화면이 꺼져 있을 때도 허용한 Health Connect 기록을 확인할 수 있어요."
            else "Health Connect 기록은 앱을 열었을 때 확인해요."
    }
    private var allowed by mutableStateOf(false)
    private var permissionMessage by mutableStateOf("")
    private var permittedRevision by mutableIntStateOf(0)
    private val clock = DateTimeFormatter.ofPattern("M/d HH:mm:ss").withZone(ZoneId.systemDefault())

    override fun onResume() { super.onResume(); allowed = identity.sharingAllowed; permittedRevision++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PhoneAppTheme { DailyScreen() } }
    }

    @Composable private fun DailyScreen() {
        var confirmAuto by remember { mutableStateOf(false) }
        if (sharingReview) com.samsung.health.mysteps.presentation.ui.SharingConsentDialog(api::disclosure, accept = {
            identity.acceptDisclosure(it); allowed = identity.sharingAllowed; sharingReview = false
            confirmAuto = enablingAuto && allowed; enablingAuto = false
        }, close = { sharingReview = false; enablingAuto = false })
        val settings by store.settings.collectAsStateWithLifecycle()
        val packet by store.packet.collectAsStateWithLifecycle()
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var records by remember { mutableStateOf(emptyList<HealthReading>()) }
        var query by remember { mutableStateOf("") }
        var goal by remember(settings.goal) { mutableStateOf(settings.goal) }
        val history = remember(settings.receiving, allowed) { mutableStateListOf<Map<String,String>>() }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (isActive) { now = System.currentTimeMillis(); delay(5_000) } }
        }
        LaunchedEffect(settings.receiving, settings.samsung, settings.healthConnect, permittedRevision) {
            records = emptyList()
            if (settings.receiving && (settings.samsung || settings.healthConnect)) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) { records = gateway.synced(); delay(60_000) }
            }
        }
        val points = remember(packet, now, settings.receiving) { store.readings(now) }
        Scaffold { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("내 건강 가이드", style = MaterialTheme.typography.headlineMedium) }
                item { Toggle("건강 가이드 사용", settings.receiving) {
                    store.receive(it, withWatch = false); if (!it) DailyCoachWorker.schedule(this@DailyCoachActivity, false)
                } }
                if (settings.receiving) {
                    item { Text("어떤 기록을 함께 볼까요?", style = MaterialTheme.typography.titleMedium) }
                    item { Toggle("워치 기록 받기", settings.watch, store::watch) }
                    if (settings.watch) item { Text(when {
                        packet == null -> "워치에서 먼저봄을 열고 ‘일상 연동 시작’을 눌러주세요."
                        packet?.stopped == true -> "워치에서 연동을 중지했어요."
                        now - (packet?.sent ?: 0L) > 90_000 -> "워치 연결을 기다리고 있어요. 마지막으로 받은 시각은 ${clock.format(Instant.ofEpochMilli(packet!!.sent))}"
                        else -> "워치가 연결됐어요. 마지막으로 받은 시각은 ${clock.format(Instant.ofEpochMilli(packet!!.sent))}"
                    }) }
                    if (points.isNotEmpty()) item { OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            points.sortedBy { it.metric.ordinal }.forEach {
                                val kind = it.kind(now)
                                Text("${it.metric.label}  ${formatValue(it.value)} ${it.metric.unit} ($kind, ${clock.format(Instant.ofEpochMilli(it.at))})")
                            }
                        }
                    } }
                    item { Toggle("삼성 헬스에 직접 연결", settings.samsung) { if (it) requestSamsung() else store.samsung(false) } }
                    if (connect.available()) item {
                        Toggle("헬스 커넥트로 삼성 헬스 연결", settings.healthConnect) {
                            if (it) healthPermissions.launch(HealthConnectRecords.readPermissions) else store.healthConnect(false)
                        }
                        Text("삼성 헬스의 Health Connect 설정에서 공유한 항목을 읽어요. 원하는 항목만 허용할 수 있어요.",
                            style = MaterialTheme.typography.bodySmall)
                        if (settings.healthConnect) TextButton(onClick = { healthPermissions.launch(HealthConnectRecords.readPermissions) }) {
                            Text("읽을 항목 선택")
                        }
                        if (settings.healthConnect && settings.automatic && connect.supportsBackground())
                            TextButton(onClick = { backgroundPermission.launch(setOf(HealthConnectRecords.BACKGROUND)) }) { Text("앱을 닫아도 기록 읽기") }
                    } else item { Text("폰의 Health Connect를 설치하거나 업데이트하면 삼성 헬스에서 공유한 항목도 연결할 수 있어요.",
                        style = MaterialTheme.typography.bodySmall) }
                    if (permissionMessage.isNotBlank()) item { Text(permissionMessage) }
                    if (settings.samsung || settings.healthConnect) item {
                        if (settings.samsung) TextButton(onClick = ::requestSamsung) { Text("삼성 헬스 읽기 권한 선택") }
                        if (records.isEmpty()) Text("지난 24시간 동안 공유된 기록이 없어요.")
                        else records.forEach { Text("${it.label}  ${formatValue(it.value)} ${it.unit} (${it.source}, ${clock.format(Instant.ofEpochMilli(it.at))})") }
                    }
                    item {
                        Toggle("내가 남긴 컨디션과 활동 함께 보기", settings.checkins, store::includeCheckins)
                        Text("오늘 고른 컨디션과 활동 태그만 써요. 일기 본문은 보내지 않아요.", style = MaterialTheme.typography.bodySmall)
                    }
                    item { OutlinedTextField(goal, { goal = it.take(160) }, label = { Text("요즘 챙기고 싶은 것") }, placeholder = { Text("야근 다음 날은 무리하지 않고 싶어") }, modifier = Modifier.fillMaxWidth())
                        if (goal != settings.goal) TextButton(onClick = { store.goal(goal) }) { Text("목표 저장") }
                    }
                    item { Toggle("대화와 통화에 연결한 기록 사용", settings.chatHealth, store::chatHealth) }
                    item { Toggle("코치가 먼저 제안하기", settings.automatic) { enable ->
                        if (enable && !allowed) { enablingAuto = true; reviewSharing() }
                        else if (enable) confirmAuto = true
                        else { store.automatic(false); DailyCoachWorker.schedule(this@DailyCoachActivity, false) }
                    } }
                    if (settings.automatic) item {
                        Text("먼저 제안받을 시간", style = MaterialTheme.typography.titleMedium)
                        Row {
                            TextButton(onClick = { chooseTime(settings.startMinute) { store.window(it, store.settings.value.endMinute) } }) {
                                Text("시작 " + formatTime(settings.startMinute))
                            }
                            TextButton(onClick = { chooseTime(settings.endMinute) { store.window(store.settings.value.startMinute, it) } }) {
                                Text("종료 " + formatTime(settings.endMinute))
                            }
                        }
                        Text("밤을 넘기는 시간도 선택할 수 있어요. 시작과 종료가 같으면 하루 종일이에요.",
                            style = MaterialTheme.typography.bodySmall)
                        if (settings.pausedUntil > now) Text("다음 제안은 ${clock.format(Instant.ofEpochMilli(settings.pausedUntil))} 이후에 받아요")
                        TextButton(onClick = { store.pauseUntil(if (settings.pausedUntil > now) 0 else now + 24 * DailyCoaching.HOUR) }) {
                            Text(if (settings.pausedUntil > now) "제안 다시 받기" else "24시간 제안 쉬기")
                        }
                    }
                    if (settings.suggestion.isNotBlank()) item {
                        Text("나에게 온 제안", style = MaterialTheme.typography.titleMedium)
                        Text(settings.suggestion)
                        if (settings.careMap) OutlinedButton(onClick = { NearbyCare.open(this@DailyCoachActivity, CareSearch.categoryFor(settings.goal)) }) { Text("주변 병원 지도") }
                        if (settings.outcome.isEmpty()) Row {
                            TextButton(onClick = { store.respond(settings.suggestion, true) }) { Text("해봤어요") }
                            TextButton(onClick = { store.respond(settings.suggestion, false) }) { Text("이번엔 건너뛸게요") }
                        } else Text("내 응답: ${settings.outcome}", style = MaterialTheme.typography.bodySmall)
                    }
                    item { Text("내 기록으로 묻기", style = MaterialTheme.typography.titleMedium) }
                    items(history.size) { i -> Text((if (history[i]["role"] == "user") "나\n" else "먼저봄\n") + history[i]["text"]) }
                    item {
                        OutlinedTextField(query, { query = it.take(1600) }, modifier = Modifier.fillMaxWidth(), label = { Text("잠을 설쳤는데 오늘은 어떻게 보낼까?") })
                        Button(enabled = !busy && query.isNotBlank(), onClick = {
                            if (!allowed) { reviewSharing(); return@Button }
                            val question = query.trim(); busy = true
                            val version = store.generation()
                            scope.launch {
                                try {
                                    val answer = gateway.ask(question, history.toList())
                                    if (version == store.generation() && identity.sharingAllowed) {
                                        history.add(mapOf("role" to "user", "text" to question))
                                        history.add(mapOf("role" to "assistant", "text" to CoachCopy.plain(answer)))
                                        query = ""; permissionMessage = ""
                                    }
                                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                                    permissionMessage = "응답을 받지 못했어요. 연결과 전송 동의를 확인해 주세요."
                                    allowed = identity.sharingAllowed
                                } finally { busy = false }
                            }
                        }) { Text(if (busy) "응답 기다리는 중" else if (allowed) "기록과 질문 보내기" else "전송 안내 보기") }
                        Text("질문을 보내면 내 목표와 위에서 선택한 기록을 먼저봄과 AI 제공자가 함께 읽어요.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                item { TextButton(onClick = ::finish) { Text("돌아가기") } }
            }
        }
        if (confirmAuto) AlertDialog(onDismissRequest = { confirmAuto = false }, title = { Text("일상 코칭을 켤까요?") },
            text = { Text("새 기록이 들어오면 목표와 선택한 기록, 지난 제안에 남긴 응답을 AI에 보내요. 수면, 식사, 활동과 직접 남긴 컨디션도 선택할 수 있어요. 정한 시간에 하루 두 번까지 살피고, 도움이 될 때만 알려드려요. 잠금 화면에는 측정값이 뜨지 않아요.") },
            confirmButton = { TextButton(onClick = {
                confirmAuto = false
                if (identity.sharingAllowed && settings.receiving) {
                    store.automatic(true); DailyCoachWorker.schedule(this@DailyCoachActivity, true)
                    DailyCoachWorker.onActivity(this@DailyCoachActivity)
                    if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }) { Text("자동 코칭 켜기") } }, dismissButton = { TextButton(onClick = { confirmAuto = false }) { Text("취소") } })
    }

    @Composable private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Switch(value, change)
        }
    }
    private fun formatValue(n: Double): String = java.text.DecimalFormat("0.##").format(n)
    private fun formatTime(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
    private fun chooseTime(minute: Int, picked: (Int) -> Unit) {
        android.app.TimePickerDialog(this, { _, h, m -> picked(h * 60 + m) }, minute / 60, minute % 60, true).show()
    }
    private fun reviewSharing() { sharingReview = true }
    private fun requestSamsung() { lifecycleScope.launch {
        try {
            val granted = samsung.requestPermissions(SamsungDailyRecords.permissions, this@DailyCoachActivity)
            if (store.settings.value.receiving) store.samsung(granted.isNotEmpty())
            permissionMessage = if (granted.isEmpty()) "허용된 삼성 헬스 항목이 없어요." else ""
            permittedRevision++
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            permissionMessage = "삼성 헬스 연결을 확인해 주세요. 워치에서 직접 들어오는 값은 계속 볼 수 있어요."
        }
    } }
}
