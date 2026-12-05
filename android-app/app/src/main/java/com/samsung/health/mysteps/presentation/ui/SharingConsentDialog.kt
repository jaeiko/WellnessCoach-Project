package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.data.api.SharingDisclosure
import kotlinx.coroutines.CancellationException

@Composable
fun SharingConsentDialog(load: suspend () -> SharingDisclosure, accept: (String) -> Unit, close: () -> Unit) {
    var disclosure by remember { mutableStateOf<SharingDisclosure?>(null) }
    var error by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val uri = LocalUriHandler.current
    LaunchedEffect(attempt) {
        error = false
        try {
            val current = load()
            require(current.version.isNotBlank() && current.provider.isNotBlank())
            disclosure = current
        } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
    }
    AlertDialog(onDismissRequest = close, title = { Text("코치에게 기록을 보낼까요?") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val info = disclosure
            if (info != null) {
                Text("메시지와 함께 보낸 건강 기록은 코치 서버에서 ${info.provider}로 전달돼요. 일반 채팅의 대화와 설문 답변은 Firebase에 저장돼요. 최근 대화 40개는 이 기기에도 보관해요. 통화는 기기에서 말한 내용을 글로 바꿔 같은 대화에 보내요. 연결한 기록을 대화에 쓸지는 따로 고를 수 있어요.")
                Text("먼저 제안받기를 켜면 목표와 선택한 건강 기록, 지난 제안에 남긴 응답도 보내요. 직접 남긴 컨디션과 활동 태그는 따로 선택할 수 있어요. 일기 본문은 초안을 부탁할 때, 상담 메모는 예약할 때만 보내요.")
                info.media?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    if (info.geminiCache) Text("지식 자료를 찾을 때는 Google Gemini에도 질문을 보내요.")
                info.policyUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                    TextButton(onClick = { uri.openUri(url) }) { Text("개인정보 처리방침") }
                }
                Text("설정에서 언제든 전송을 끌 수 있어요.")
            } else if (error) Text("전송 안내를 불러오지 못했어요. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.")
            else Text("전송할 곳을 확인하고 있어요.")
        } },
        confirmButton = {
            if (error) TextButton(onClick = { attempt++ }) { Text("다시 시도") }
            else TextButton(enabled = disclosure != null, onClick = { disclosure?.let { accept(it.version) } }) { Text("전송 허용") }
        }, dismissButton = { TextButton(onClick = close) { Text("취소") } })
}
