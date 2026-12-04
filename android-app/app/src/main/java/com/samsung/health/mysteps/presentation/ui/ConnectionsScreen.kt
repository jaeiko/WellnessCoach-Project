package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.presentation.MainViewModel

@Composable
fun ConnectionsScreen(viewModel: MainViewModel, onConnect: () -> Unit, onPrivacy: (Boolean) -> Unit) {
    val sharing by viewModel.sharingAllowed.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { Text("연결과 개인정보", style = MaterialTheme.typography.headlineMedium) }
        item { MetricEmpty("기록 출처", if (BuildConfig.WELLNESS_DEMO) "합성 데모 데이터" else "Samsung Health", if (BuildConfig.WELLNESS_DEMO) "화면 확인을 위한 합성 기록이에요. 실제 기기 권한은 요청하지 않아요." else if (state.permissionsGranted) "걸음과 수면 기록의 읽기 권한이 연결되어 있어요." else "아직 건강 기록이 연결되지 않았어요.") }
        if (!BuildConfig.WELLNESS_DEMO) item { Button(onClick = onConnect) { Text("Samsung Health 권한 연결") } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("코치에게 기록 보내기", style = MaterialTheme.typography.titleLarge)
                Text(if (BuildConfig.WELLNESS_DEMO) "데모에서는 메시지와 합성 기록을 설정된 데모 서버로 보내요. Google Gemini와 Firebase는 호출하지 않아요. 컨디션 체크인은 이 기기에만 저장돼요." else "대화를 전송하면 입력한 메시지와 분석에 필요한 선택 날짜의 걸음·수면 기록이 코치 서버, 설정한 AI 모델, Firebase로 전송돼요. 컨디션 체크인은 이 기기에만 저장돼요. 자동 백그라운드 업로드는 꺼져 있어요.", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("대화와 분석 기록 전송 허용", Modifier.weight(1f))
                    Switch(checked = sharing, onCheckedChange = { allow -> if (allow) onPrivacy(false) else viewModel.setSharingAllowed(false) }, enabled = !BuildConfig.WELLNESS_DEMO, modifier = Modifier.semantics { contentDescription = "대화와 분석 기록 전송 허용" })
                }
                Text("동의를 꺼도 이미 전송된 기록은 삭제되지 않아요. 계정과 기록 삭제에서 기기 기록과 서버 계정을 함께 지울 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { TextButton(onClick = { onPrivacy(true) }) { Text("계정과 기록 삭제") } }
        item { MetricEmpty("지원 범위", "일상 습관을 위한 코치", "의료 진단이나 치료 판단 기능은 제공하지 않아요. 심박수·Wear OS 동기화·캘린더 등록은 현재 코치에서 지원하지 않아요.") }
    }
}
