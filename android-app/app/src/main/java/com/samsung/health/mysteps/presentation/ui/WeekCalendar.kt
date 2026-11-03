package com.samsung.health.mysteps.presentation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.data.model.Day
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun WeekCalendar(days: List<Day>, onDateSelected: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        days.forEach { day ->
            val enabled = !day.date.isAfter(LocalDate.now())
            Surface(modifier = Modifier.weight(1f).selectable(selected = day.isSelected, enabled = enabled, role = Role.Tab, onClick = { onDateSelected(day.date) }),
                shape = RoundedCornerShape(18.dp),
                color = if (day.isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (day.isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)) {
                Column(Modifier.heightIn(min = 68.dp).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN), style = MaterialTheme.typography.labelMedium)
                    Text(day.date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
