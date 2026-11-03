package com.samsung.health.mysteps.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.domain.Permissions
import com.samsung.health.mysteps.presentation.ui.*
import com.samsung.health.mysteps.presentation.ui.theme.PhoneAppTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    @Inject lateinit var healthDataStore: HealthDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val days by viewModel.weekDays.collectAsStateWithLifecycle()
            val selectedDate by viewModel.selectedDate.collectAsStateWithLifecycle()
            val chatVisible by viewModel.isChatVisible.collectAsStateWithLifecycle()
            var tab by rememberSaveable { mutableIntStateOf(0) }
            val activeTab = if (chatVisible) 1 else tab
            PhoneAppTheme {
                Scaffold(
                    bottomBar = {
                        NavigationBar(tonalElevation = 0.dp, containerColor = MaterialTheme.colorScheme.surface) {
                            listOf("하루 기록", "웰니스 코치", "연결과 개인정보").forEachIndexed { index, title ->
                                NavigationBarItem(selected = activeTab == index,
                                    onClick = { tab = index; if (index == 1) viewModel.showChat() else viewModel.hideChat() },
                                    icon = { Icon(listOf(Icons.Outlined.Dashboard, Icons.Outlined.ChatBubbleOutline, Icons.Outlined.Shield)[index], contentDescription = null) },
                                    label = { Text(title) })
                            }
                        }
                    }
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                      Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                        when (activeTab) {
                            1 -> ChatScreen(viewModel)
                            2 -> ConnectionsScreen(viewModel, onConnect = { requestHealthPermissions() })
                            else -> DashboardScreen(
                                steps = state.steps, sleepData = state.sleepData, heartRateData = state.heartRateData,
                                weekDays = days, onDateSelected = viewModel::onDateSelected,
                                selectedDate = selectedDate, hasRecords = state.hasRecords, isLoading = state.isLoading,
                                statusMessage = state.message, isDemo = BuildConfig.WELLNESS_DEMO,
                                onConnect = { requestHealthPermissions() }, onRefresh = viewModel::readAllHealthData,
                                onCoach = viewModel::showChat, onPersona = viewModel::setDemoPersona,
                            )
                        }
                      }
                    }
                }
            }
        }
    }

    private fun requestHealthPermissions() {
        if (BuildConfig.WELLNESS_DEMO) return
        lifecycleScope.launch {
            try {
                val result = healthDataStore.requestPermissions(Permissions.PERMISSIONS, this@MainActivity)
                viewModel.userAcceptedPermissions(result.containsAll(Permissions.PERMISSIONS))
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { viewModel.userAcceptedPermissions(false) }
        }
    }
}
