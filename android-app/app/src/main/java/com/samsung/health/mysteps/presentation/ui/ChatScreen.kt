package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.data.model.ChatMessage
import com.samsung.health.mysteps.data.model.Sender
import com.samsung.health.mysteps.presentation.MainViewModel

@Composable
fun ChatScreen(viewModel: MainViewModel, onDaily: () -> Unit, onReview: () -> Unit) {
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val sending by viewModel.isSending.collectAsStateWithLifecycle()
    val failed by viewModel.failedMessage.collectAsStateWithLifecycle()
    val sharing by viewModel.sharingAllowed.collectAsStateWithLifecycle()
    var attachRecords by rememberSaveable { mutableStateOf(false) }
    var attachDaily by rememberSaveable { mutableStateOf(false) }
    val daily by viewModel.dailySettings.collectAsStateWithLifecycle()
    val day by viewModel.selectedDate.collectAsStateWithLifecycle()
    val useDaily = !BuildConfig.WELLNESS_DEMO && daily.receiving && day == java.time.LocalDate.now()
    var input by rememberSaveable { mutableStateOf("") }
    val inputLimit = if (attachDaily && useDaily) 1600 else 4000
    val canSend = !sending && (BuildConfig.WELLNESS_DEMO || sharing) && input.length <= inputLimit
    fun send() { if (input.isNotBlank() && canSend) { viewModel.sendMessage(input, attachRecords, attachDaily && useDaily); input = "" } }
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text("웰니스 코치", style = MaterialTheme.typography.headlineMedium)
            Text(if (BuildConfig.WELLNESS_DEMO) "데모 응답 · 실제 AI 분석 아님" else "나의 기록에서 시작하는 작은 변화", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!sharing && !BuildConfig.WELLNESS_DEMO) {
            Card(Modifier.padding(horizontal = 20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("메시지와 선택 날짜의 건강 기록이 코치 서버·설정한 AI 모델·Firebase로 전송돼요. 동의한 뒤 대화를 시작할 수 있어요.")
                    Button(onClick = onReview) { Text("전송에 동의하고 시작") }
                }
            }
        }
        LazyColumn(Modifier.weight(1f), reverseLayout = true, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (sending) item { Text("코치가 답변을 준비하고 있어요…", style = MaterialTheme.typography.bodyMedium) }
            items(messages.reversed()) { MessageBubble(it) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("이렇게 시작해보세요", style = MaterialTheme.typography.labelLarge)
                    listOf("오늘 내 기록 분석해줘", "이번 주 작은 습관을 정하고 싶어").forEach { prompt ->
                        OutlinedButton(onClick = { viewModel.sendMessage(prompt, attachRecords, attachDaily && useDaily) }, enabled = canSend) { Text(prompt) }
                    }
                }
            }
        }
        if (!BuildConfig.WELLNESS_DEMO) Row(verticalAlignment = Alignment.CenterVertically) {
            if (useDaily) {
                Checkbox(checked = attachDaily, onCheckedChange = { attachDaily = it })
                Text("일상 코치로 묻기 · 현재 기록 사용", Modifier.weight(1f))
            }
            TextButton(onClick = onDaily) { Text("워치 일상 코칭") }
        }
        if (!(useDaily && attachDaily)) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = attachRecords, onCheckedChange = { attachRecords = it })
            Text("선택한 날짜의 기록으로 질문하기")
        }
        if (failed != null) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("연결하지 못했어요. 입력한 메시지를 다시 보낼 수 있어요.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = viewModel::retryMessage, enabled = !sending) { Text("재시도") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = input, onValueChange = { if (it.length <= inputLimit || it.length < input.length) input = it }, modifier = Modifier.weight(1f),
                label = { Text(if (input.length > inputLimit) "일상 코치 질문은 최대 1,600자예요" else "코치에게 메시지") }, shape = RoundedCornerShape(24.dp), maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
            FilledIconButton(onClick = { send() }, enabled = canSend && input.isNotBlank(), modifier = Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Outlined.Send, "메시지 전송") }
        }
    }
}

@Composable
fun MessageBubble(message: ChatMessage) {
    val user = message.sender == Sender.USER
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        Text(if (user) "나" else "웰니스 코치", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
            Text(message.text, Modifier.widthIn(max = 500.dp).padding(16.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
