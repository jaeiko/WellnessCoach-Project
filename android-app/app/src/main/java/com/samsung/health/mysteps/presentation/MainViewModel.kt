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
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.json.JSONObject
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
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
    var dayAttachment: Boolean
        get() = identity.dayAttachment
        set(value) { identity.dayAttachment=value }
    val practice get() = identity.practice
    fun guide(id: String?) = identity.guides.find { it.id == id }
    fun setChatHealth(enabled: Boolean) {
        if (enabled != dailySettings.value.chatHealth) recordUseChanged()
        if (!enabled) identity.pocket.run(JSONObject().put("op","eraseReadings"))
        dailyCoach.setChatHealth(enabled)
    }
    fun recordUseChanged() {
        conversationGeneration++
        inFlight?.cancel()
        inFlight = null
        _isSending.value = false
        _failedMessage.value = null
        retryAction = null
        _chatMessages.update { if (it.lastOrNull()?.sender == Sender.USER) it.dropLast(1) else it }
    }
    fun respondToSuggestion(done: Boolean) = dailyCoach.respond(dailySettings.value.suggestion, done)
    fun pauseToday() = dailyCoach.pauseToday()
    private var conversationGeneration = 0L
    private var inFlight: Deferred<String?>? = null
    private fun pocketTurn(text: String, records: Boolean, write: Boolean) = identity.pocket.run(
        JSONObject().put("op","turn").put("text",text).put("records",records), write)
    fun isDeviceCommand(text: String) = identity.commands.parse(text) != null || pocketTurn(text,false,false).has("text")

    private fun savedContext(records: Boolean): JsonObject {
        val req = JSONObject().put("op","context").put("records",records)
        identity.practice.value?.let { req.put("practice", JSONObject(com.google.gson.Gson().toJson(it))) }
        return JsonParser.parseString(identity.pocket.run(req,false).getJSONObject("context").toString()).asJsonObject
    }

    private suspend fun gatherDays(selected: Boolean, daily: Boolean, generation: Long, days: Long = 7) {
        if (!selected && !daily) return
        val today=LocalDate.now()
        val opts=dailySettings.value
        for (offset in 0L until days) {
            val day=today.minusDays(offset)
            val (steps,sleep) = if(BuildConfig.WELLNESS_DEMO) recordsFor(day) else {
                val grants=healthHistory.access()
                val access=HistoryAccess(connectSteps=grants.connectSteps && (selected||opts.healthConnect),
                    connectSleep=grants.connectSleep && (selected||opts.healthConnect),
                    samsungSteps=grants.samsungSteps && (selected||opts.samsung),
                    samsungSleep=grants.samsungSleep && (selected||opts.samsung))
                healthHistory.day(day,access).let { it.steps to it.sleep }
            }
            if(generation!=conversationGeneration) return
            val count=steps.count ?: if(daily) dailyCoach.watchDaySteps(day) else null
            val row=JSONObject().put("date",day.toString()).put("steps",count).put("sleep",sleep?.totalSleepMinutes)
                .put("source",if(BuildConfig.WELLNESS_DEMO) "예시 기록" else "연결한 건강 앱과 워치")
            identity.pocket.run(JSONObject().put("op","observe").put("records",true).put("day",day.toString()).put("row",row))
        }
    }

    suspend fun liveTicket(selected: Boolean, daily: Boolean): String {
        val records = selected || daily
        val generation=conversationGeneration
        val (uid,token)=identity.credentials()
        val history=_chatMessages.value.drop(1).filter { !it.onDevice && (records || it.withRecords==false) }.takeLast(10)
            .map { mapOf("role" to if(it.sender==Sender.USER) "user" else "assistant","text" to it.text.take(4000)) }
        if (records) gatherDays(selected, daily, generation, days=1)
        val context = savedContext(records)
        if (daily) dailyCoach.chatContext(2200)?.let { context.addProperty("latestWatchAndPhone", it) }
        check(generation==conversationGeneration && identity.sharingAllowed)
        val result=chatApiService.voiceSession(mapOf("userId" to uid,"context" to context,"history" to history),token)
        check(generation==conversationGeneration && identity.sharingAllowed)
        return result.toString()
    }

    fun voiceTurn(user: String, coach: String, records: Boolean, interrupted: Boolean) {
        if(!identity.sharingAllowed) return
        val turns=buildList {
            if(user.isNotBlank()) add(ChatMessage(user.take(4000),Sender.USER,withRecords=records))
            if(coach.isNotBlank()) add(ChatMessage(coach.take(3990)+(if(interrupted) " …" else ""),Sender.MODEL,withRecords=records))
            if(user.isNotBlank() && !interrupted) {
                val memo=identity.pocket.run(JSONObject().put("op","spoken").put("text",user).put("records",records))
                if(memo.has("text")) add(ChatMessage(memo.getString("text"),Sender.MODEL,onDevice=true,withRecords=records))
            }
        }
        _chatMessages.update { it+turns };identity.rememberChat(_chatMessages.value.drop(1))
    }

    suspend fun mealPhoto(jpeg: String, id: String, day: String) {
        if(_isSending.value) error("지금 답변이 끝나면 다시 골라 주세요.")
        _isSending.value=true
        val generation=conversationGeneration
        try {
            val (uid,token)=identity.credentials()
            val estimate=chatApiService.analyzeMeal(mapOf("userId" to uid,"jpeg" to jpeg),token)
            if(generation!=conversationGeneration || !identity.sharingAllowed) return
            val result=identity.pocket.run(JSONObject().put("op","photo").put("id",id).put("day",day)
                .put("photo",JSONObject(estimate.toString())))
            localAnswer("식사 사진 기록",result.getString("text"),suggestions=listOf("식사 수정 방법","오늘 식사 기록 보여줘"))
        } finally { if(generation==conversationGeneration) _isSending.value=false }
    }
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
                    val uid = identity.verifiedPhoneUid
                    if (uid == null) {
                        _state.value = State()
                        return@launch
                    }
                    if (!identity.healthSetupComplete(uid)) {
                        val access = healthHistory.access()
                        _state.value = State(access = access, permissionsGranted = access.any)
                        return@launch
                    }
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
        if (_sharingAllowed.value && !allowed) forgetConversation()
        _sharingAllowed.value = allowed
    }

    fun setSharingAllowed(allowed: Boolean) {
        identity.sharingAllowed = allowed
        _sharingAllowed.value = allowed
        if (!allowed) forgetConversation()
    }

    private fun forgetConversation() {
        conversationGeneration++
        inFlight?.cancel()
        inFlight = null
        _isSending.value = false
        _failedMessage.value = null
        retryAction = null
        _chatMessages.value = listOf(greeting)
    }

    private fun localAnswer(question: String, reply: String, place: String? = null, shareText: String? = null, emergency: Boolean = false, taskReference: String? = null, suggestions: List<String> = emptyList(), source: String? = null): Deferred<String?> {
        _chatMessages.update { it + ChatMessage(question.trim(), Sender.USER, onDevice = true) +
            ChatMessage(reply, Sender.MODEL, nearbyCategory = place, shareText = shareText, onDevice = true, emergency = emergency, taskReference = taskReference, suggestions = suggestions, source = source) }
        identity.rememberChat(_chatMessages.value.drop(1))
        return CompletableDeferred(reply)
    }

    private fun measuredFact(message: String, steps: Boolean, attachDay: Boolean, attachDaily: Boolean): Deferred<String?> {
        if (!attachDay && !attachDaily) return localAnswer(message, "기록 사용이 꺼져 있어요. 함께 볼 기록은 ‘기록 연결’에서 고를 수 있어요.")
        val date = LocalDate.now().minusDays(recordDayOffset(message))
        val generation = conversationGeneration
        _isSending.value = true
        return viewModelScope.async {
            try {
                val (stepData, sleep) = if (BuildConfig.WELLNESS_DEMO) recordsFor(date) else {
                    val grants = healthHistory.access()
                    val options = dailySettings.value
                    val access = HistoryAccess(connectSteps = steps && grants.connectSteps && (attachDay || options.healthConnect),
                        samsungSteps = steps && grants.samsungSteps && (attachDay || options.samsung),
                        connectSleep = !steps && grants.connectSleep && (attachDay || options.healthConnect),
                        samsungSleep = !steps && grants.samsungSleep && (attachDay || options.samsung))
                    healthHistory.day(date, access).let { it.steps to it.sleep }
                }
                if (generation != conversationGeneration) return@async null
                val count = stepData.count ?: if (steps && attachDaily) dailyCoach.watchDaySteps(date) else null
                val minutes = sleep?.totalSleepMinutes
                val answer = when {
                    steps && count != null -> if ("숫자로만" in message) count.toString() else "${java.text.NumberFormat.getIntegerInstance(java.util.Locale.KOREA).format(count)}걸음이에요."
                    !steps && minutes != null -> "${minutes / 60}시간 ${minutes % 60}분이에요."
                    else -> "${date}에 확인된 ${if (steps) "걸음" else "수면"} 기록이 없어요."
                }
                localAnswer(message, answer).await()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (generation == conversationGeneration) localAnswer(message, "건강 기록을 읽지 못했어요. 기록 연결을 확인해 주세요.").await() else null }
            finally { if (generation == conversationGeneration) _isSending.value = false }
        }.also { inFlight = it }
    }

    fun sendMessage(message: String, attachRecords: Boolean = false, attachDaily: Boolean = false): Deferred<String?>? {
        if (_isSending.value || message.trim().length !in 1..4000) return null
        val includeRecords=attachRecords || attachDaily
        val local=pocketTurn(message,includeRecords,false)
        if(local.has("text")) {
            val generation=conversationGeneration
            _isSending.value=true
            return viewModelScope.async {
                try {
                    if(includeRecords && ("문진" in message || "요약" in message || "건강 분석" in message))
                        gatherDays(attachRecords,attachDaily,generation)
                    if(generation!=conversationGeneration) return@async null
                    val result=pocketTurn(message,includeRecords,true)
                    val suggestions=result.optJSONArray("suggestions")
                    localAnswer(message,result.getString("text"),shareText=result.optString("shareText").ifEmpty { null },
                        suggestions=(0 until (suggestions?.length()?:0)).map { suggestions!!.getString(it) }).await()
                } finally { if(generation==conversationGeneration)_isSending.value=false }
            }.also { inFlight=it }
        }
        identity.commands.parse(message)?.let { command ->
            if (command.action == "factSteps" || command.action == "factSleep")
                return measuredFact(message, command.action == "factSteps", attachRecords, attachDaily)
            val lastAnswer = _chatMessages.value.drop(1).lastOrNull { it.sender == Sender.MODEL }
            val result = runCatching { identity.runCommand(command, lastAnswer?.let { it.shareText ?: it.text }, lastAnswer?.taskReference) }
                .getOrElse { return localAnswer(message, "기기에 남긴 건강 실천을 읽거나 저장하지 못했어요. 다시 시도해 주세요.") }
            return localAnswer(message, result.text, place = result.map, shareText = result.shareText, emergency = result.emergency,
                taskReference = result.taskReference, suggestions = result.suggestions, source = result.source)
        }
        val place = CareSearch.categoryFor(message).takeIf { CareSearch.requested(message) }
        if (place != null && !CareSearch.includesHealthQuestion(message))
            return localAnswer(message, "지도에서 가까운 $place 위치와 가는 길을 확인하세요.", place)
        if (!canSend()) return null
        if (!BuildConfig.WELLNESS_DEMO && dailySettings.value.automatic) {
            val command = withoutCallName(message).trimEnd('.', '!')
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
        val generation = conversationGeneration
        val selected = _selectedDate.value
        val today = LocalDate.now()
        val date = when {
            recordDayOffset(message) > 0 -> today.minusDays(recordDayOffset(message))
            "오늘" in message || "지금" in message -> today
            attachDaily && !attachRecords -> today
            else -> selected
        }
        val freshDaily = attachDaily && date == today && dailySettings.value.receiving
        val shareRecords = attachRecords || attachDaily
        val prior = _chatMessages.value.drop(1).zipWithNext()
            .filter { (user, answer) -> user.sender == Sender.USER && answer.sender == Sender.MODEL && !user.onDevice && !answer.onDevice && (shareRecords || user.withRecords == false) }
            .takeLast(5).flatMap { (user, answer) -> listOf(user, answer) }
        val privateTurn = !BuildConfig.WELLNESS_DEMO && !needsCoachTool(message)
        val history = prior.takeLast(10).map {
            mapOf("role" to (if (it.sender == Sender.USER) "user" else "assistant"), "text" to it.text.take(4000))
        }
        if (freshDaily && privateTurn) {
            _chatMessages.update { it + ChatMessage(text = message.trim(), sender = Sender.USER, withRecords = shareRecords) }
            return submit(message, place) { ChatResponse(dailyCoach.ask(message, history, savedContext(shareRecords))) }
        }
        val wantsRecords = attachRecords || (attachDaily && date != today)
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
            if (!BuildConfig.WELLNESS_DEMO) check(identity.sharingAllowed && generation == conversationGeneration)
            if (privateTurn) {
                val turn = conversationRequest(user, message.trim(), identity.coachStyle, history, payload)
                ChatResponse(chatApiService.dailyCoach(turn.copy(context=savedContext(shareRecords)), token).text)
            } else {
                chatApiService.sendMessage(ChatRequest(user, identity.chatSession() + (if (shareRecords) "_with_records" else "_without_records"), message.trim(), payload, date.toString(), savedContext(shareRecords)), token)
            }
        }
        _chatMessages.update { it + ChatMessage(text = message.trim(), sender = Sender.USER, withRecords = shareRecords) }
        return submit(message, place, request = request)
    }

    private fun canSend() = !_isSending.value && (BuildConfig.WELLNESS_DEMO || _sharingAllowed.value)

    private fun submit(message: String, place: String?, request: suspend () -> ChatResponse): Deferred<String?>? {
        if (!canSend()) return null
        _isSending.value = true
        _failedMessage.value = null
        retryAction = null
        val generation = conversationGeneration
        return viewModelScope.async {
            try {
                val response = request()
                require(response.chatResponse.isNotBlank())
                if (generation != conversationGeneration || (!BuildConfig.WELLNESS_DEMO && !identity.sharingAllowed)) return@async null
                val reply = CoachCopy.forQuestion(response.chatResponse, message)
                _chatMessages.update { it + ChatMessage(text = reply, sender = Sender.MODEL, nearbyCategory = place, withRecords = _chatMessages.value.lastOrNull()?.withRecords) }
                identity.rememberChat(_chatMessages.value.drop(1))
                reply
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                if (generation != conversationGeneration || (!BuildConfig.WELLNESS_DEMO && !identity.sharingAllowed)) return@async null
                _failedMessage.value = message
                retryAction = { if (generation == conversationGeneration) submit(message, place, request) }
                null
            } finally {
                if (generation == conversationGeneration) { _isSending.value = false; refreshPrivacy() }
            }
        }.also { inFlight = it }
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
