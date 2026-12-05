package com.samsung.health.mysteps.presentation.ui

import androidx.compose.ui.platform.LocalDensity

import android.Manifest
import android.content.Intent
import android.widget.Toast
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.R
import com.samsung.health.mysteps.data.model.ChatMessage
import com.samsung.health.mysteps.data.model.Sender
import com.samsung.health.mysteps.domain.*
import com.samsung.health.mysteps.presentation.ConversationAudio
import com.samsung.health.mysteps.presentation.MainViewModel
import com.samsung.health.mysteps.presentation.NearbyCare
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(viewModel: MainViewModel, onDaily: () -> Unit, onReview: (() -> Unit) -> Unit, onConnect: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val sending by viewModel.isSending.collectAsStateWithLifecycle()
    val failed by viewModel.failedMessage.collectAsStateWithLifecycle()
    val sharing by viewModel.sharingAllowed.collectAsStateWithLifecycle()
    val guide by viewModel.dailySettings.collectAsStateWithLifecycle()
    val packet by viewModel.packet.collectAsStateWithLifecycle()
    val day by viewModel.selectedDate.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val demo = BuildConfig.WELLNESS_DEMO
    var sheet by rememberSaveable { mutableStateOf(false) }
    var attachDay by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val live = !demo && guide.receiving && guide.chatHealth && (!attachDay || day == LocalDate.now())
    val limit = if (live) 1600 else 4000
    val scope = rememberCoroutineScope()
    val audio = remember(context) { ConversationAudio(context) }
    var call by remember { mutableStateOf<Job?>(null) }
    var phase by remember { mutableStateOf<VoicePhase?>(null) }
    val currentLive by rememberUpdatedState(live)
    val currentDay by rememberUpdatedState(attachDay)
    var records by remember { mutableStateOf(listOf<HealthReading>()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(lifecycle, guide.receiving, guide.samsung, guide.healthConnect) {
        records = emptyList()
        if (guide.receiving && (guide.samsung || guide.healthConnect)) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { records = viewModel.latestRecords(); delay(60_000) }
        }
    }
    LaunchedEffect(lifecycle, guide.watch) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { now = System.currentTimeMillis(); delay(if (guide.watch) 10_000 else 60_000) }
        }
    }
    fun hangUp() { call?.cancel(); audio.stop() }
    DisposableEffect(audio) { onDispose { call?.cancel(); audio.close() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { hangUp() }
    LaunchedEffect(sharing) { if (!sharing && !demo) hangUp() }
    fun begin() {
        if (call?.isActive == true) return
        notice = ""
        call = scope.launch {
            try {
                voiceConversation(audio::listen, { text ->
                    if (text.length > if (currentLive) 1600 else 4000) error("말한 내용이 길어요. 짧게 나눠 말해 주세요.")
                    viewModel.sendMessage(text, currentDay, currentLive)?.await()
                }, audio::speak) { phase = it }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice = e.message ?: "통화 연결을 확인해 주세요. 글로도 이어갈 수 있어요." }
            finally { audio.stop(); phase = null }
        }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && (demo || viewModel.sharingAllowed.value) && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) begin()
        else if (!granted) notice = "통화하려면 마이크를 허용해 주세요. 글로는 바로 대화할 수 있어요."
    }
    fun requestMic() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
        else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun toggleCall() {
        if (phase != null) { hangUp(); return }
        if (!sharing && !demo) onReview(::requestMic) else requestMic()
    }
    fun send(text: String) {
        if (text.isBlank() || sending || phase != null || text.length > limit) return
        if (!demo && !sharing && !viewModel.isDeviceCommand(text) && (!CareSearch.requested(text) || CareSearch.includesHealthQuestion(text))) {
            input = text
            onReview { if (viewModel.sendMessage(text.trim(), currentDay, currentLive) != null) { input = ""; notice = "" } }
            return
        }
        if (viewModel.sendMessage(text.trim(), attachDay, live) != null) { input = ""; notice = "" }
    }

    val practice by viewModel.practice.collectAsStateWithLifecycle()
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    val due = practice?.takeIf { it.dueOn(today) }
    val activeSuggestion = guide.suggestion.takeIf { guide.automatic && sharing && it.isNotBlank() }
    val thread = remember(messages, activeSuggestion, guide.suggestedAt) {
        val conversation = messages.drop(1).toMutableList()
        if (activeSuggestion != null) conversation.add(ChatMessage(activeSuggestion, Sender.MODEL, guide.suggestedAt))
        conversation.sortedBy { it.timestamp }
    }
    val list = rememberLazyListState()
    val newest = thread.lastOrNull()
    LaunchedEffect(newest, sending) { if (list.firstVisibleItemIndex < 2) list.scrollToItem(0) }
    val latestWatch = packet?.takeIf { guide.watch && !it.stopped && now - it.sent in -5_000..90_000 }
    val dataStatus = when {
        demo -> "예시 기록"
        !live -> "기록 연결"
        latestWatch != null -> "워치 기록 수신 중"
        records.isNotEmpty() -> "건강 기록 연결됨"
        guide.checkins -> "컨디션 함께 보기"
        else -> "기록 기다리는 중"
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Surface(color = colors.surface.copy(alpha = 0.86f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(11.dp), color = Color(0xFF10483F)) {
                    Image(painterResource(R.drawable.brand_mark), null, Modifier.size(38.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("웰시코기", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { sheet = true }) { Text(dataStatus, style = MaterialTheme.typography.labelMedium) }
                FilledTonalButton(onClick = ::toggleCall, enabled = phase != null || !sending,
                    contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Icon(if (phase == null) Icons.Outlined.Call else Icons.Outlined.CallEnd, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp)); Text(if (phase == null) "통화" else "종료")
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
        phase?.let { mode ->
            Row(Modifier.fillMaxWidth().background(colors.primaryContainer).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(mode.description, Modifier.weight(1f).padding(vertical = 7.dp), color = colors.onPrimaryContainer,
                    style = MaterialTheme.typography.bodyMedium)
                if (mode == VoicePhase.SPEAKING) TextButton(onClick = audio::interruptSpeech) { Text("내가 말할게") }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (thread.isEmpty()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 22.dp, vertical = if (maxHeight > 320.dp) 16.dp else 8.dp),
                    verticalArrangement = Arrangement.Top) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Image(painterResource(R.drawable.corgi), "웰시코기 웰코", Modifier.size(80.dp, 58.dp))
                            Text("오늘 몸은 어때요?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SuggestionChip(onClick = { send("잠을 설쳤는데 오늘은 어떻게 쉴까?") }, label = { Text("잠을 설쳤어") })
                            SuggestionChip(onClick = { send("내 건강 실천 보여줘") }, label = { Text("건강 실천") })
                            SuggestionChip(onClick = { send("근처 병원을 찾아줘") }, label = { Text("주변 병원 찾기") })
                        }
                        if (!demo && maxHeight > 280.dp) {
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = colors.outlineVariant)
                            val snapshot = buildList {
                                state.steps.count?.let { add("${java.text.NumberFormat.getInstance(java.util.Locale.KOREA).format(it)}걸음") }
                                state.sleepData?.let { add("수면 ${it.totalSleepMinutes / 60}시간 ${it.totalSleepMinutes % 60}분") }
                            }.joinToString(", ")
                            val linked = state.access.any || guide.receiving
                            Surface(color = Color.Transparent, onClick = { if (linked) sheet = true else onConnect() }) {
                                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Outlined.Link, null, tint = colors.primary, modifier = Modifier.size(22.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(if (linked) "연결한 건강 기록" else "삼성 헬스 연결", style = MaterialTheme.typography.titleSmall)
                                        Text(snapshot.ifBlank { if (linked) dataStatus else "수면과 걸음 중 함께 볼 기록을 골라요." },
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            } else LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (sending) item(key = "thinking") { ThinkingCorgi() }
                items(thread.asReversed()) { message ->
                    val proposed = activeSuggestion != null && message.timestamp == guide.suggestedAt && message.text == activeSuggestion
                    MessageBubble(message, proposed, viewModel.guide(message.source))
                    if (message === newest && !sending && phase == null && !message.suggestions.isNullOrEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            message.suggestions.forEach { choice ->
                                SuggestionChip(onClick = { send(choice) }, label = { Text(choice.removePrefix("건강 실천에 ").removeSuffix(" 추가해줘")) })
                            }
                        }
                    }
                    if (proposed) {
                        if (guide.careMap) TextButton(onClick = { NearbyCare.open(context, CareSearch.categoryFor(guide.goal)) }) { Text("주변 병원 지도") }
                        if (guide.outcome.isBlank()) FlowRow {
                            TextButton(onClick = { viewModel.respondToSuggestion(true) }) { Text("해봤어요") }
                            TextButton(onClick = { viewModel.respondToSuggestion(false) }) { Text("이번엔 건너뛸게요") }
                            TextButton(onClick = { send("30분 뒤에 다시 알려줘") }, enabled = phase == null && !sending) { Text("30분 뒤 알림") }
                        } else Text("내 응답: ${guide.outcome}", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (due != null && phase == null && !sending && input.isEmpty() && WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text("${due.started}에 고른 ‘${due.title}’, 어땠어요?", style = MaterialTheme.typography.labelLarge)
                FlowRow {
                    TextButton(onClick = { send("오늘 실천을 마쳤어") }) { Text("해봤어요") }
                    TextButton(onClick = { send("오늘 실천은 건너뛸게") }) { Text("건너뛰었어요") }
                    TextButton(onClick = { send("실천 확인은 오늘은 묻지 마") }) { Text("오늘은 묻지 마") }
                }
            }
        }
        if (notice.isNotEmpty() || failed != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(notice.ifBlank { "답변을 받지 못했어요." }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            if (failed != null) TextButton(onClick = viewModel::retryMessage, enabled = !sending) { Text("다시 보내기") }
            else IconButton(onClick = { notice = "" }) { Icon(Icons.Outlined.Close, "닫기", Modifier.size(16.dp)) }
        }
        Surface(color = colors.surface.copy(alpha = 0.92f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = input, onValueChange = { if (it.length <= limit || it.length < input.length) input = it },
                    modifier = Modifier.weight(1f), placeholder = { Text("코치에게 메시지") }, shape = RoundedCornerShape(21.dp), maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(input) }))
                FilledIconButton(onClick = { send(input) }, enabled = input.isNotBlank() && input.length <= limit && !sending && phase == null,
                    modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Outlined.Send, "메시지 전송", Modifier.size(20.dp)) }
            }
        }
    }
    if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("함께 볼 기록", style = MaterialTheme.typography.titleLarge)
            if (!demo && guide.receiving) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("대화와 통화에 연결한 기록 사용", Modifier.weight(1f)); Switch(guide.chatHealth, viewModel::setChatHealth)
                }
                val times = latestWatch?.readings?.map { it.at }.orEmpty() + records.map { it.at }
                times.maxOrNull()?.let { at ->
                    val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M월 d일 HH:mm"))
                    Text("가장 최근 기록  $time", style = MaterialTheme.typography.bodySmall)
                }
                if (guide.automatic) TextButton(onClick = { viewModel.pauseToday(); sheet = false; notice = "오늘은 먼저 제안하지 않을게요." }) { Text("오늘은 먼저 제안받지 않기") }
            }
            if (!live) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = attachDay, onCheckedChange = { viewModel.recordUseChanged(); attachDay = it })
                Text("${day.monthValue}월 ${day.dayOfMonth}일 걸음과 수면 첨부")
            }
            if (!demo) {
                TextButton(onClick = { sheet = false; onConnect() }) { Text(if (state.access.any) "삼성 헬스 연결 관리" else "삼성 헬스 연결") }
                TextButton(onClick = { sheet = false; onDaily() }) { Text("건강 가이드와 워치 설정") }
            }
            TextButton(onClick = { sheet = false; NearbyCare.open(context) }) { Text("주변 병원 지도") }
            if (!demo && !sharing) TextButton(onClick = { sheet = false; onReview {} }) { Text("전송 동의 보기") }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, proposed: Boolean, guide: com.samsung.health.mysteps.domain.HealthGuide?) {
    val context = LocalContext.current
    val user = message.sender == Sender.USER
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        if (!user) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Image(painterResource(R.drawable.corgi_face), null, Modifier.size(28.dp))
            Text(if (proposed) "웰코가 먼저 건넨 제안" else "웰코", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(Modifier.widthIn(max = minOf(560.dp, maxWidth * if (user) 0.83f else 0.94f)),
            shape = RoundedCornerShape(18.dp),
            color = if (user) colors.primaryContainer else Color.Transparent) {
            Text(message.text, Modifier.padding(horizontal = if (user) 14.dp else 3.dp, vertical = if (user) 10.dp else 3.dp),
                style = MaterialTheme.typography.bodyLarge)
        }
        }
        if (guide != null) TextButton(onClick = {
            try { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(guide.url))) }
            catch (_: android.content.ActivityNotFoundException) { Toast.makeText(context, "원문을 열 수 없어요.", Toast.LENGTH_SHORT).show() }
        }) { Text(guide.publisher + " 원문") }
        if (message.emergency) OutlinedButton(onClick = {
            try { context.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:119"))) }
            catch (_: android.content.ActivityNotFoundException) { Toast.makeText(context, "휴대폰의 전화 앱에서 119를 눌러 주세요.", Toast.LENGTH_LONG).show() }
        }) { Text("한국 119 전화 열기") }
        message.shareText?.let { text ->
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                try { context.startActivity(Intent.createChooser(send, null)) }
                catch (_: android.content.ActivityNotFoundException) { Toast.makeText(context, "공유할 앱을 열 수 없어요.", Toast.LENGTH_SHORT).show() }
            }) { Text("공유할 앱 선택") }
        }
        message.nearbyCategory?.let { category ->
            OutlinedButton(onClick = { NearbyCare.open(context, category) }) { Text(if (category in listOf("헬스장", "보건소", "건강센터")) "주변 ${category} 지도" else "주변 병원 지도") }
        }
    }
}
