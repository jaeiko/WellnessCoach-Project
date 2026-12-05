package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.domain.stepProgress
import java.util.Locale

@Composable
fun StepsFromTodayCard(stepCount: Long?, stepGoal: Int) {
    if (stepCount == null) {
        MetricEmpty("하루 걸음", "걸음 미기록", "이 날짜의 걸음 측정값이 없어요.")
        return
    }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Outlined.DirectionsWalk, null); Text("하루 걸음", style = MaterialTheme.typography.titleMedium) }
            Text("${String.format(Locale.KOREAN, "%,d", stepCount)} 걸음", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (stepGoal > 0) {
                LinearProgressIndicator(progress = { stepProgress(stepCount, stepGoal) }, modifier = Modifier.fillMaxWidth().height(10.dp), trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                Text("목표 ${String.format(Locale.KOREAN, "%,d", stepGoal)}걸음의 ${(stepProgress(stepCount, stepGoal) * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
