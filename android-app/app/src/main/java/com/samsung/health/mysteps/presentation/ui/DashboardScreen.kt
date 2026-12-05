package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.data.model.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DashboardScreen(
    steps: StepData, sleepData: SleepData?, heartRateData: HeartRateData?,
    weekDays: List<Day>, onDateSelected: (LocalDate) -> Unit,
    selectedDate: LocalDate = LocalDate.now(), hasRecords: Boolean = true,
    isLoading: Boolean = false, statusMessage: String? = null, isDemo: Boolean = false,
    onConnect: () -> Unit = {}, onRefresh: () -> Unit = {}, onCoach: () -> Unit = {},
    onJournal: () -> Unit = {},
    onPersona: (String) -> Unit = {},
    onDaily: () -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WELLNESS COACH", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text(if (selectedDate == LocalDate.now()) "나의 하루, 가볍게" else "그날의 기록 돌아보기", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(selectedDate.format(DateTimeFormatter.ofPattern("yyyy년 M월 d일 EEEE", Locale.KOREAN)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onRefresh, enabled = !isLoading) { Icon(Icons.Outlined.Refresh, "기록 새로고침") }
            }
        }
        if (isDemo) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("데모 · 합성 기록 / 실제 건강 분석 아님", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                var expanded by remember { mutableStateOf(false) }
                var persona by remember { mutableStateOf("일반 기록") }
                Box {
                    OutlinedButton(onClick = { expanded = true }) { Text("시나리오: $persona"); Icon(Icons.Outlined.ExpandMore, null) }
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        listOf("일반 기록", "신규 사용자", "0걸음", "수면 미기록").forEach { name ->
                            DropdownMenuItem(text = { Text(name) }, onClick = { persona = name; expanded = false; onPersona(name) })
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("이번 주", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { onDateSelected(LocalDate.now()) }) { Text("오늘로") }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = { onDateSelected(selectedDate.minusWeeks(1)) }) { Icon(Icons.Outlined.ChevronLeft, "이전 주 기록") }
                Text(selectedDate.format(DateTimeFormatter.ofPattern("yyyy년 M월", Locale.KOREAN)), style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { onDateSelected(minOf(selectedDate.plusWeeks(1), LocalDate.now())) }, enabled = selectedDate.isBefore(LocalDate.now().minusDays((LocalDate.now().dayOfWeek.value - 1).toLong()))) { Icon(Icons.Outlined.ChevronRight, "다음 주 기록") }
            }
            WeekCalendar(weekDays, onDateSelected)
        }
        if (isLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("기록을 불러오고 있어요", style = MaterialTheme.typography.bodyMedium) }
        if (statusMessage != null) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Link, null)
                    Text("내 기록부터 연결해요", style = MaterialTheme.typography.titleMedium)
                    Text(statusMessage, style = MaterialTheme.typography.bodyMedium)
                    if (!isDemo) Button(onClick = onConnect) { Text("Samsung Health 연결") }
                }
            }
        }
        if (hasRecords && !isLoading) {
            item { StepsFromTodayCard(steps.count, steps.goal) }
            item {
                if (sleepData != null) SleepSummaryCard(sleepData)
                else MetricEmpty("수면", "아직 기록이 없어요", "선택한 날짜의 수면 기록이 없어요. 값이 기록되면 여기에 표시돼요.")
            }
            if (heartRateData != null) item {
                MetricEmpty("심박수", "${heartRateData.lastHeartRate} bpm", "최근 측정: ${heartRateData.lastMeasuredTime}")
            }
        }
        if (!isDemo) item { OutlinedButton(onClick = onDaily) { Text("워치 측정값과 일상 코칭 열기") } }
        item { DailyCheckIn(selectedDate); OutlinedButton(onClick = onJournal) { Text("이 날짜의 마음 일기 쓰기") } }
        item {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(24.dp), onClick = onCoach) {
                Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("기록을 작은 습관으로", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text("웰니스 코치와 오늘을 돌아보세요", style = MaterialTheme.typography.bodyMedium)
                    }
                    Icon(Icons.Outlined.ArrowForward, "웰니스 코치 열기")
                }
            }
        }
        item { Text(if (isDemo) "출처: 합성 데모 데이터 · 의료 판단에 사용하지 마세요." else "출처: Samsung Health · 기기에 기록된 값만 표시해요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun MetricEmpty(title: String, value: String, description: String) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
