package com.samsung.health.mysteps.presentation.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DailyCheckIn(date: LocalDate) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("local_checkins", Context.MODE_PRIVATE) }
    var energy by remember(date) { mutableStateOf(preferences.getString(date.toString(), null)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        energy = preferences.getString(date.toString(), null)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (date == LocalDate.now()) "오늘의 컨디션은?" else "그날의 컨디션은?", style = MaterialTheme.typography.titleMedium)
        Text("직접 남기는 기록 · 이 기기에만 저장해요", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("피곤해요", "보통이에요", "가뿐해요").forEach { label ->
                FilterChip(selected = energy == label, onClick = { energy = label; preferences.edit().putString(date.toString(), label).apply() }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        if (energy != null) Text("${date.monthValue}월 ${date.dayOfMonth}일 · $energy", style = MaterialTheme.typography.bodyMedium)
    }
}
