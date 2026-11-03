package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.data.model.SleepData

@Composable
fun SleepSummaryCard(sleepData: SleepData) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Outlined.Bedtime, null); Text("수면 기록", style = MaterialTheme.typography.titleMedium) }
            Text("${sleepData.totalSleepMinutes / 60}시간 ${sleepData.totalSleepMinutes % 60}분", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
            Text("선택일 전날 정오부터 선택일 정오까지", style = MaterialTheme.typography.bodySmall)
            sleepData.stages.groupBy { it.stage }.forEach { (stage, records) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(when(stage) { "AWAKE" -> "깬 시간"; "LIGHT" -> "얕은 수면"; "DEEP" -> "깊은 수면"; "REM" -> "렘 수면"; else -> "기타 기록" }, style = MaterialTheme.typography.bodyMedium)
                    Text("${records.sumOf { it.durationMinutes }}분", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
