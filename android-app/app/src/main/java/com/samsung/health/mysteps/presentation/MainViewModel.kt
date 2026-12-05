package com.samsung.health.mysteps.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.samsung.android.sdk.health.data.error.HealthDataException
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
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val arePermissionsGrantedUseCase: ArePermissionsGrantedUseCase,
    private val readStepDataUseCase: ReadStepDataUseCase,
    private val readSleepDataUseCase: ReadSleepDataUseCase,
    private val chatApiService: ChatApiService,
    private val identity: UserIdentity,
    private val dailyCoach: DailyCoachGateway,
) : ViewModel() {
    private val sessionId = "session_${UUID.randomUUID()}"
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate = _selectedDate.asStateFlow()
    val weekDays = MutableStateFlow(createWeekDays(LocalDate.now()))
    private val _isChatVisible = MutableStateFlow(false)
    val isChatVisible = _isChatVisible.asStateFlow()
    private val _chatMessages = MutableStateFlow(listOf(ChatMessage(
        text = if (BuildConfig.WELLNESS_DEMO) "데모 코치예요. 합성 기록과 정해진 응답으로 화면을 살펴볼 수 있어요. 실제 AI 분석은 실행하지 않아요."
        else "오늘의 기록을 함께 돌아볼까요? 기록된 데이터와 직접 알려주신 내용을 바탕으로 작은 습관을 찾아드릴게요.",
        sender = Sender.MODEL)))
    val chatMessages = _chatMessages.asStateFlow()
    private val _isSending = MutableStateFlow(false)
    val isSending = _isSending.asStateFlow()
    private val _failedMessage = MutableStateFlow<String?>(null)
    val failedMessage = _failedMessage.asStateFlow()
    private val _sharingAllowed = MutableStateFlow(identity.sharingAllowed)
    val sharingAllowed = _sharingAllowed.asStateFlow()
    val dailySettings get() = dailyCoach.settings
    private var readJob: Job? = null
    private var retryAction: (() -> Unit)? = null
    var demoPersona = "일반 기록"
        private set

    init { if (BuildConfig.WELLNESS_DEMO) readAllHealthData() else checkPermissions() }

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

    fun checkPermissions() {
        if (BuildConfig.WELLNESS_DEMO) return
        viewModelScope.launch {
            try {
                userAcceptedPermissions(arePermissionsGrantedUseCase())
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { healthReadFailed() }
        }
    }

    fun readAllHealthData() {
        readJob?.cancel()
        val date = _selectedDate.value
        _state.update { it.copy(isLoading = true, hasRecords = false, sleepData = null, heartRateData = null, message = null) }
        readJob = viewModelScope.launch {
            try {
                if (BuildConfig.WELLNESS_DEMO) {
                    val missing = demoPersona == "신규 사용자"
                    val (steps, sleep) = recordsFor(date)
                    _state.value = State(permissionsGranted = !missing, steps = steps, sleepData = sleep,
                        hasRecords = !missing, isLoading = false,
                        message = if (missing) "건강 기록을 연결하면 하루의 변화를 볼 수 있어요." else null)
                } else if (_state.value.permissionsGranted) {
                    val steps = readStepDataUseCase(date)
                    val sleep = readSleepDataUseCase(date)
                    _state.update { it.copy(steps = steps, sleepData = sleep, hasRecords = true, isLoading = false) }
                } else {
                    _state.update { it.copy(isLoading = false, message = "Samsung Health에서 읽기 권한을 연결해주세요.") }
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { healthReadFailed() }
        }
    }

    private fun healthReadFailed() {
        _state.update { it.copy(isLoading = false, hasRecords = false, message = "건강 기록을 읽지 못했어요. Samsung Health 설치와 권한을 확인하고 다시 연결해주세요.") }
    }

    fun refreshPrivacy() { _sharingAllowed.value = identity.sharingAllowed }

    fun setSharingAllowed(allowed: Boolean) {
        identity.sharingAllowed = allowed
        _sharingAllowed.value = allowed
    }

    fun sendMessage(message: String, attachRecords: Boolean = false, attachDaily: Boolean = false) {
        if (!canSend() || message.isBlank()) return
        val selected = _selectedDate.value
        val date = if ("오늘" in message) LocalDate.now() else selected
        if (attachDaily && !BuildConfig.WELLNESS_DEMO && date == LocalDate.now() && dailySettings.value.receiving) {
            val history = _chatMessages.value.drop(1).takeLast(6).map {
                mapOf("role" to (if (it.sender == Sender.USER) "user" else "assistant"), "text" to it.text.take(4000))
            }
            _chatMessages.update { it + ChatMessage(text = message.trim(), sender = Sender.USER) }
            submit(message) { ChatResponse(dailyCoach.ask(message, history)) }
            return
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
            chatApiService.sendMessage(ChatRequest(user, sessionId, message.trim(), payload, date.toString()), token)
        }
        _chatMessages.update { it + ChatMessage(text = message.trim(), sender = Sender.USER) }
        submit(message, request)
    }

    private fun canSend() = !_isSending.value && (BuildConfig.WELLNESS_DEMO || _sharingAllowed.value)

    private fun submit(message: String, request: suspend () -> ChatResponse) {
        if (!canSend()) return
        _isSending.value = true
        _failedMessage.value = null
        retryAction = null
        viewModelScope.launch {
            try {
                val response = request()
                require(response.chatResponse.isNotBlank())
                _chatMessages.update { it + ChatMessage(text = response.chatResponse.trim(), sender = Sender.MODEL) }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                _failedMessage.value = message
                retryAction = { submit(message, request) }
            } finally { _isSending.value = false; refreshPrivacy() }
        }
    }

    suspend fun recordsFor(date: LocalDate, persona: String = demoPersona): Pair<StepData, SleepData?> {
        if (!BuildConfig.WELLNESS_DEMO) return readStepDataUseCase(date) to readSleepDataUseCase(date)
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
    fun showChat() { _isChatVisible.value = true }
    fun hideChat() { _isChatVisible.value = false }
    fun userAcceptedPermissions(agreed: Boolean) {
        _state.update { it.copy(permissionsGranted = agreed) }
        readAllHealthData()
    }
    fun handleHealthDataException(e: HealthDataException) { healthReadFailed() }
}

data class State(
    val permissionsGranted: Boolean = false,
    val steps: StepData = StepData(0, 6000, arrayListOf()),
    val sleepData: SleepData? = null,
    val heartRateData: HeartRateData? = null,
    val hasRecords: Boolean = false,
    val isLoading: Boolean = false,
    val message: String? = null,
)
