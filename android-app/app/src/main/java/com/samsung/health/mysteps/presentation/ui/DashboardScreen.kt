package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.samsung.health.mysteps.R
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
import com.samsung.health.mysteps.domain.HistoryAccess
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
    onDaily: () -> Unit = {}, onCare: () -> Unit = {}, onCheckin: () -> Unit = {},
    suggestion: String = "",
    access: HistoryAccess = HistoryAccess(), stepsFailed: Boolean = false, sleepFailed: Boolean = false,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(9.dp), color = androidx.compose.ui.graphics.Color(0xFF10483F)) {
                            Image(painterResource(R.drawable.brand_mark), null, Modifier.size(32.dp))
                        }
                        Text("웰시코기", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(if (selectedDate == LocalDate.now()) "오늘의 건강 기록" else "건강 기록", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(selectedDate.format(DateTimeFormatter.ofPattern("yyyy년 M월 d일 EEEE", Locale.KOREAN)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onRefresh, enabled = !isLoading) { Icon(Icons.Outlined.Refresh, "기록 새로고침") }
            }
        }
        if (isDemo) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("예시 건강 기록이에요.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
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
        if (!isDemo) item {
            if (suggestion.isNotBlank()) OutlinedCard(onClick = onDaily, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("나에게 온 제안", style = MaterialTheme.typography.labelLarge)
                    Text(suggestion)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDaily) { Text("내 건강 가이드") }
                OutlinedButton(onClick = onCare) { Text("주변 병원 찾기") }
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
        if (!isLoading && !isDemo) item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("삼성 헬스", style = MaterialTheme.typography.titleMedium)
                    Text(statusMessage ?: if (access.any) access.summary else "걷거나 잔 기록을 여기에 모아 볼 수 있어요.")
                    TextButton(onClick = onConnect) { Text(if (access.any) "연결 관리" else "삼성 헬스 연결") }
                }
            }
        }
        if (isDemo && statusMessage != null) item { MetricEmpty("건강 기록", "내 기록부터 연결해요", statusMessage) }
        if (!isLoading && (hasRecords || access.any)) {
            item {
                if (stepsFailed) MetricEmpty("걸음", "걸음을 불러오지 못했어요", "잠시 뒤 새로고침해 주세요.")
                else if (access.steps || isDemo) StepsFromTodayCard(steps.count, steps.goal)
                else MetricEmpty("걸음", "걸음 읽기가 꺼져 있어요", "연결 관리에서 걸음 읽기를 허용해 주세요.")
            }
            item {
                if (sleepData != null) SleepSummaryCard(sleepData)
                else if (sleepFailed) MetricEmpty("수면", "수면을 불러오지 못했어요", "잠시 뒤 새로고침해 주세요.")
                else if (access.sleep || isDemo) MetricEmpty("수면", "아직 기록이 없어요", "삼성 헬스에 이 날짜의 수면이 있는지 확인해 주세요.")
                else MetricEmpty("수면", "수면 읽기가 꺼져 있어요", "연결 관리에서 수면 읽기를 허용해 주세요.")
            }
        }
        if (isDemo) item { OutlinedButton(onClick = onCare) { Text("주변 병원 찾기") } }
        item { DailyCheckIn(selectedDate, onCheckin); OutlinedButton(onClick = onJournal) { Text("마음 일기 쓰기") } }
        item {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(24.dp), onClick = onCoach) {
                Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("코치에게 물어보기", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                    Icon(Icons.Outlined.ArrowForward, "코치 열기")
                }
            }
        }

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
