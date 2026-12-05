package com.samsung.health.mysteps.presentation

import android.os.Bundle
import android.content.Intent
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.samsung.health.mysteps.data.UserIdentity
import com.samsung.health.mysteps.data.api.ChatApiService
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.background.DailyCoachWorker
import com.samsung.health.mysteps.presentation.ui.*
import com.samsung.health.mysteps.presentation.ui.theme.PhoneAppTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    companion object { const val OPEN_CHAT = "com.samsung.health.mysteps.OPEN_CHAT" }
    private var openChatRequest by mutableIntStateOf(0)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == OPEN_CHAT) openChatRequest++
    }

    private val viewModel: MainViewModel by viewModels()
    @Inject lateinit var identity: UserIdentity
    @Inject lateinit var api: ChatApiService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var showSharing by rememberSaveable { mutableStateOf(false) }
            var afterSharing by remember { mutableStateOf<(() -> Unit)?>(null) }
            val screens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val state by viewModel.state.collectAsStateWithLifecycle()
            val guide by viewModel.dailySettings.collectAsStateWithLifecycle()
            val days by viewModel.weekDays.collectAsStateWithLifecycle()
            val selectedDate by viewModel.selectedDate.collectAsStateWithLifecycle()
            var tab by rememberSaveable { mutableIntStateOf(0) }
            LaunchedEffect(openChatRequest) { if (openChatRequest > 0) tab = 0 }
            val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val lightBars = !androidx.compose.foundation.isSystemInDarkTheme()
            SideEffect {
                val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = lightBars
                bars.isAppearanceLightNavigationBars = lightBars
            }
            PhoneAppTheme {
                if (!BuildConfig.WELLNESS_DEMO) {
                    val firebase = remember { com.google.firebase.auth.FirebaseAuth.getInstance() }
                    var verifiedUid by remember { mutableStateOf(firebase.currentUser?.takeIf { !it.phoneNumber.isNullOrBlank() }?.uid) }
                    DisposableEffect(firebase) {
                        val listener = com.google.firebase.auth.FirebaseAuth.IdTokenListener { auth ->
                            verifiedUid = auth.currentUser?.takeIf { !it.phoneNumber.isNullOrBlank() }?.uid
                        }
                        firebase.addIdTokenListener(listener)
                        onDispose { firebase.removeIdTokenListener(listener) }
                    }
                    var finished by remember(verifiedUid) { mutableStateOf(verifiedUid?.let(identity::healthSetupComplete)==true) }
                    if (!finished) {
                        FirstRun(this@MainActivity, verifiedUid != null, state.access.any, ::requestHealthPermissions, { verifiedUid=it }) { linked ->
                            verifiedUid?.let { uid ->
                                identity.finishHealthSetup(uid,linked)
                                finished = true
                                if (linked) viewModel.readAllHealthData()
                            }
                        }
                        return@PhoneAppTheme
                    }
                }
                if (showSharing) SharingConsentDialog(api::disclosure, accept = {
                    identity.acceptDisclosure(it); viewModel.refreshPrivacy(); showSharing = false
                    val action = afterSharing; afterSharing = null; action?.invoke()
                }, close = { showSharing = false; afterSharing = null })
                Scaffold(modifier = Modifier.imePadding(), containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        if (!keyboard) NavigationBar(tonalElevation = 0.dp, containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.89f)) {
                            listOf("대화", "기록", "설정", "마음").forEachIndexed { index, title ->
                                NavigationBarItem(selected = tab == index,
                                    onClick = { if (index == 3) openMind() else tab = index },
                                    icon = { Icon(listOf(Icons.Outlined.ChatBubbleOutline, Icons.Outlined.Dashboard, Icons.Outlined.Shield, Icons.Outlined.Book)[index], contentDescription = null) },
                                    label = { Text(title) })
                            }
                        }
                    }
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                      Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                        screens.SaveableStateProvider(tab) { when (tab) {
                            0 -> ChatScreen(viewModel, onDaily = ::openDaily, onConnect = ::requestHealthPermissions, onReview = { action ->
                                afterSharing = action; showSharing = true
                            })
                            2 -> ConnectionsScreen(viewModel, onConnect = { requestHealthPermissions() },
                                onPrivacy = { erase -> if (erase) startActivity(Intent(this@MainActivity, MindActivity::class.java).putExtra("privacy", true)) else showSharing = true })
                            else -> DashboardScreen(
                                steps = state.steps, sleepData = state.sleepData, heartRateData = state.heartRateData,
                                weekDays = days, onDateSelected = viewModel::onDateSelected,
                                access = state.access, stepsFailed = state.stepsFailed, sleepFailed = state.sleepFailed,
                                selectedDate = selectedDate, hasRecords = state.hasRecords, isLoading = state.isLoading,
                                statusMessage = state.message, isDemo = BuildConfig.WELLNESS_DEMO,
                                onConnect = { requestHealthPermissions() }, onRefresh = viewModel::readAllHealthData,
                                onCoach = { tab = 0 }, onJournal = ::openMind, onPersona = viewModel::setDemoPersona,
                                onDaily = ::openDaily, onCare = { NearbyCare.open(this@MainActivity) },
                                suggestion = guide.suggestion.takeIf { guide.automatic }.orEmpty(),
                                onCheckin = { if (guide.automatic && guide.checkins) DailyCoachWorker.onActivity(this@MainActivity) },
                            )
                        } }
                      }
                    }
                }
            }
        }
    }

    private fun openMind() {
        startActivity(Intent(this, MindActivity::class.java)
            .putExtra("date", viewModel.selectedDate.value.toString()).putExtra("persona", viewModel.demoPersona))
    }
    private fun openDaily() = startActivity(Intent(this, DailyCoachActivity::class.java))

    override fun onResume() {
        super.onResume()
        viewModel.refreshPrivacy()
        if (!BuildConfig.WELLNESS_DEMO) viewModel.readAllHealthData()
    }

    private fun requestHealthPermissions() = startActivity(Intent(this, HealthConnectionActivity::class.java))
}
