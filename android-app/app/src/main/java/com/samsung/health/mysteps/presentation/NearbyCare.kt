package com.samsung.health.mysteps.presentation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.domain.CareSearch
import com.samsung.health.mysteps.presentation.ui.theme.PhoneAppTheme

class NearbyCare : ComponentActivity() {
    companion object {
        fun open(context: Context, category: String = "병원") =
            context.startActivity(Intent(context, NearbyCare::class.java).putExtra("category", category))
    }
    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PhoneAppTheme {
            var area by rememberSaveable { mutableStateOf("") }
            var category by rememberSaveable { mutableStateOf(intent.getStringExtra("category")?.takeIf { it in CareSearch.categories } ?: "병원") }
            var failed by rememberSaveable { mutableStateOf(false) }
            Scaffold { padding -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("주변 병원", style = MaterialTheme.typography.headlineMedium)
                Text("현재 위치를 쓰거나 찾고 싶은 동네를 입력하세요. 위치 권한은 지도에서 선택해요.")
                OutlinedTextField(area, { area = it.take(60) }, label = { Text("동네 또는 역 이름 (선택)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("진료과", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CareSearch.categories.forEach { name ->
                    FilterChip(selected = name == category, onClick = { category = name }, label = { Text(if (name == "병원") "전체" else name) })
                } }
                Button(onClick = {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CareSearch.mapUrl(category, area)))); failed = false }
                    catch (_: ActivityNotFoundException) { failed = true }
                }) { Text("지도에서 보기") }
                if (failed) Text("지도를 열 수 없어요. 지도 앱이나 브라우저를 사용할 수 있는지 확인해 주세요.")
                TextButton(onClick = ::finish) { Text("돌아가기") }
            } }
        } }
    }
}
