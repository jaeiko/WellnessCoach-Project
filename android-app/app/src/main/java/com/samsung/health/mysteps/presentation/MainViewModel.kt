package com.samsung.health.mysteps.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.data.api.ChatApiService
import com.samsung.health.mysteps.data.model.*
import com.samsung.health.mysteps.data.UserIdentity
import com.samsung.health.mysteps.domain.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val healthHistory: HealthHistory,
    private val chatApiService: ChatApiService,
    private val identity: UserIdentity,
    private val dailyCoach: DailyCoachGateway,
) : ViewModel() {
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate = _selectedDate.asStateFlow()
    val weekDays = MutableStateFlow(createWeekDays(LocalDate.now()))
    private val greeting = ChatMessage(
        text = if (BuildConfig.WELLNESS_DEMO) "예시 기록으로 코치와 대화해 보세요."
        else "오늘 몸 상태는 어때요? 궁금한 기록이 있으면 물어보세요.",
        sender = Sender.MODEL)
    private val _chatMessages = MutableStateFlow(listOf(greeting) + identity.recentChat())
    val chatMessages = _chatMessages.asStateFlow()
    private val _isSending = MutableStateFlow(false)
    val isSending = _isSending.asStateFlow()
    private val _failedMessage = MutableStateFlow<String?>(null)
    val failedMessage = _failedMessage.asStateFlow()
    private val _sharingAllowed = MutableStateFlow(identity.sharingAllowed)
    val sharingAllowed = _sharingAllowed.asStateFlow()
    val dailySettings get() = dailyCoach.settings
    val packet get() = dailyCoach.packet
    suspend fun latestRecords() = dailyCoach.synced()
    fun setChatHealth(enabled: Boolean) = dailyCoach.setChatHealth(enabled)
    fun respondToSuggestion(done: Boolean) = dailyCoach.respond(dailySettings.value.suggestion, done)
    fun pauseToday() = dailyCoach.pauseToday()
    private var readJob: Job? = null
    private var retryAction: (() -> Unit)? = null
    var demoPersona = "일반 기록"
        private set

    init { readAllHealthData() }

    private fun createWeekDays(date: LocalDate): List<Day> {
        val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
        return (0..6).map { Day(monday.plusDays(it.toLong()), monday.plusDays(it.toLong()) == date) }
    }

    fun onDateSelected(date: LocalDate) {
        if (date.isAfter(LocalDate.now())) return
        _selectedDate.value = date
        weekDays.value = createWeekDays(date)
        readAllHealthData()
    }

    fun setDemoPersona(persona: String) {
        if (!BuildConfig.WELLNESS_DEMO) return
        demoPersona = persona
        readAllHealthData()
    }

    fun readAllHealthData() {
        readJob?.cancel()
        val date = _selectedDate.value
        _state.update { it.copy(isLoading = true, hasRecords = false, steps = StepData(null, 0, arrayListOf()),
            sleepData = null, heartRateData = null, message = null) }
        readJob = viewModelScope.launch {
            try {
                if (BuildConfig.WELLNESS_DEMO) {
                    val missing = demoPersona == "신규 사용자"
                    val (steps, sleep) = recordsFor(date)
                    _state.value = State(permissionsGranted = !missing, steps = steps, sleepData = sleep,
                        access = HistoryAccess(connectSteps = !missing, connectSleep = !missing),
                        hasRecords = !missing, message = if (missing) "삼성 헬스를 연결하면 걸음과 수면을 볼 수 있어요." else null)
                } else {
                    val day = healthHistory.day(date)
                    _state.value = State(permissionsGranted = day.access.any, steps = day.steps, sleepData = day.sleep,
                        access = day.access, hasRecords = day.steps.count != null || day.sleep != null,
                        stepsFailed = day.stepsFailed, sleepFailed = day.sleepFailed)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _state.value = State(message = "건강 기록을 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.") }
        }
    }

    fun refreshPrivacy() {
        val allowed = identity.sharingAllowed
        if (_sharingAllowed.value && !allowed) _chatMessages.value = listOf(greeting)
        _sharingAllowed.value = allowed
    }

    fun setSharingAllowed(allowed: Boolean) {
        identity.sharingAllowed = allowed
        _sharingAllowed.value = allowed
        if (!allowed) _chatMessages.value = listOf(greeting)
    }

    private fun localAnswer(question: String, reply: String, place: String? = null): Deferred<String?> {
        _chatMessages.update { it + ChatMessage(question.trim(), Sender.USER) + ChatMessage(reply, Sender.MODEL, nearbyCategory = place) }
        identity.rememberChat(_chatMessages.value.drop(1))
        return CompletableDeferred(reply)
    }

    fun sendMessage(message: String, attachRecords: Boolean = false, attachDaily: Boolean = false): Deferred<String?>? {
        if (_isSending.value || message.isBlank()) return null
        val place = CareSearch.categoryFor(message).takeIf { CareSearch.requested(message) }
        if (place != null && (!canSend() || !CareSearch.includesHealthQuestion(message)))
            return localAnswer(message, "지도에서 가까운 $place 위치와 가는 길을 확인하세요.", place)
        if (!canSend()) return null
        if (!BuildConfig.WELLNESS_DEMO && dailySettings.value.automatic) {
            val command = message.trim().trimEnd('.', '!')
            if (command in setOf("오늘은 제안 그만", "오늘은 알림 쉬기", "오늘은 제안 쉬기", "오늘은 먼저 말하지 마")) {
                pauseToday()
                return localAnswer(message, "오늘은 먼저 말을 걸지 않을게요. 내일부터 다시 챙길게요.")
            }
            if (command in setOf("30분 뒤에 다시 알려줘", "30분 뒤 다시 알려줘", "반 시간 뒤에 다시 알려줘"))
                return localAnswer(message, dailyCoach.remindLater())
            val done = when (command) {
                "해봤어요", "해봤어", "실천했어" -> true
                "이번엔 건너뛸게요", "건너뛸게", "이번엔 쉴게" -> false
                else -> null
            }
            val guide = dailySettings.value
            if (done != null && guide.suggestion.isNotBlank() && guide.outcome.isBlank()) {
                respondToSuggestion(done)
                return localAnswer(message, if (done) "해봤다고 기록했어요. 다음 제안에 참고할게요." else "이번 제안은 건너뛴 걸로 기록했어요.")
            }
        }
        val selected = _selectedDate.value
        val today = LocalDate.now()
        val date = when {
            "오늘" in message || "지금" in message -> today
            "그저께" in message -> today.minusDays(2)
            "어제" in message -> today.minusDays(1)
            attachDaily && !attachRecords -> today
            else -> selected
        }
        if (attachDaily && "설문" !in message && !BuildConfig.WELLNESS_DEMO && date == LocalDate.now() && dailySettings.value.receiving) {
            val history = _chatMessages.value.drop(1).takeLast(6).map {
                mapOf("role" to (if (it.sender == Sender.USER) "user" else "assistant"), "text" to it.text.take(4000))
            }
            _chatMessages.update { it + ChatMessage(text = message.trim(), sender = Sender.USER) }
            return submit(message, place) { ChatResponse(dailyCoach.ask(message, history)) }
        }
        val wantsRecords = attachRecords || listOf("분석", "걸음", "걸었", "수면", "얼마나 잤").any { it in message }
        val snapshot = _state.value
        val persona = demoPersona
        var payload: Map<String, Any>? = null
        var prepared = false
        val request = suspend {
            if (!prepared) {
                payload = if (wantsRecords && snapshot.permissionsGranted) {
                    val (steps, sleep) = if (date == selected && snapshot.hasRecords && !snapshot.isLoading)
                        snapshot.steps to snapshot.sleepData else recordsFor(date, persona)
                    healthPayload(date, steps, sleep) + ("source" to if (BuildConfig.WELLNESS_DEMO) "synthetic_demo" else "samsung_health")
                } else if (wantsRecords) mapOf("date" to date.toString()) else null
                prepared = true
            }
            val (user, token) = identity.credentials()
            if (!BuildConfig.WELLNESS_DEMO) check(identity.sharingAllowed)
            chatApiService.sendMessage(ChatRequest(user, identity.chatSession(), message.trim(), payload, date.toString()), token)
        }
        _chatMessages.update { it + ChatMessage(text = message.trim(), sender = Sender.USER) }
        return submit(message, place, request)
    }

    private fun canSend() = !_isSending.value && (BuildConfig.WELLNESS_DEMO || _sharingAllowed.value)

    private fun submit(message: String, place: String?, request: suspend () -> ChatResponse): Deferred<String?>? {
        if (!canSend()) return null
        _isSending.value = true
        _failedMessage.value = null
        retryAction = null
        return viewModelScope.async {
            try {
                val response = request()
                require(response.chatResponse.isNotBlank())
                if (!BuildConfig.WELLNESS_DEMO && !identity.sharingAllowed) return@async null
                val reply = CoachCopy.plain(response.chatResponse)
                _chatMessages.update { it + ChatMessage(text = reply, sender = Sender.MODEL, nearbyCategory = place) }
                identity.rememberChat(_chatMessages.value.drop(1))
                reply
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                _failedMessage.value = message
                retryAction = { submit(message, place, request) }
                null
            } finally { _isSending.value = false; refreshPrivacy() }
        }
    }

    suspend fun recordsFor(date: LocalDate, persona: String = demoPersona): Pair<StepData, SleepData?> {
        if (!BuildConfig.WELLNESS_DEMO) return healthHistory.day(date).let { it.steps to it.sleep }
        val count = when (persona) {
            "신규 사용자" -> null
            "0걸음" -> 0L
            else -> 4280L + date.dayOfMonth * 37L
        }
        val sleep = if (count == null || persona == "수면 미기록") null else
            SleepData(427, listOf(SleepStage("DEEP", 86), SleepStage("LIGHT", 247), SleepStage("REM", 94)))
        return StepData(count, 6000, arrayListOf()) to sleep
    }

    fun retryMessage() { retryAction?.invoke() }

}

data class State(
    val permissionsGranted: Boolean = false,
    val steps: StepData = StepData(null, 0, arrayListOf()),
    val access: HistoryAccess = HistoryAccess(),
    val stepsFailed: Boolean = false,
    val sleepFailed: Boolean = false,
    val sleepData: SleepData? = null,
    val heartRateData: HeartRateData? = null,
    val hasRecords: Boolean = false,
    val isLoading: Boolean = false,
    val message: String? = null,
)
