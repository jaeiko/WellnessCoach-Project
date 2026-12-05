package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
        item { Text("삼성 헬스", style = MaterialTheme.typography.titleLarge)
            Text(if (BuildConfig.WELLNESS_DEMO) "예시 기록을 보여주고 있어요." else state.access.summary)
            if (!BuildConfig.WELLNESS_DEMO) TextButton(onClick = onConnect) { Text("연결 관리") }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("코치에게 기록 보내기", style = MaterialTheme.typography.titleLarge)
                Text(if (BuildConfig.WELLNESS_DEMO) "데모에서는 메시지와 합성 기록을 설정된 데모 서버로 보내요. Google Gemini와 Firebase는 호출하지 않아요. 컨디션 체크인은 이 기기에만 저장돼요." else "허용하면 코치에게 메시지와 선택한 건강 기록을 보낼 수 있어요.", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth().toggleable(value = sharing, enabled = !BuildConfig.WELLNESS_DEMO,
                    role = Role.Switch, onValueChange = { allow -> if (allow) onPrivacy(false) else viewModel.setSharingAllowed(false) }),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("대화와 분석 기록 전송 허용", Modifier.weight(1f))
                    Switch(checked = sharing, onCheckedChange = null, enabled = !BuildConfig.WELLNESS_DEMO)
                }
                Text("이미 보낸 대화는 아래에서 계정과 함께 삭제할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { TextButton(onClick = { onPrivacy(true) }) { Text("계정과 기록 삭제") } }
    }
}
