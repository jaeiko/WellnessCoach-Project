package com.samsung.health.mysteps.domain

data class DeviceCommand(val action: String, val value: String)
data class PracticeEntry(val guideId: String, val title: String, val started: String, val status: String = "active", val closed: String = "", val snoozed: String? = null) {
    fun dueOn(day: String) = status == "active" && started < day && snoozed != day
    fun actedOn(day: String) = started == day || closed == day || snoozed == day
}
data class HealthGuide(val id: String, val name: String, val lighter: String, val aliases: List<String>,
                       val why: String, val publisher: String, val url: String, val reviewed: String, val reviewBy: String)
data class DeviceReply(val text: String, val log: List<PracticeEntry>, val shareText: String? = null,
                       val emergency: Boolean = false, val taskReference: String? = null, val map: String? = null,
                       val suggestions: List<String> = emptyList(), val source: String? = null)

private val callName = Regex("""^(?:웰코야|웰시코기야)[\s,.!~…]*|^(?:웰코|웰시코기)[\s,!:]+""")
fun withoutCallName(text: String) = text.trim().replaceFirst(callName, "").trim()

class ChatCommands(source: String) {
    private val rules = source.lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.map {
        val (action, pattern) = it.split('\t', limit = 2)
        action to Regex(pattern)
    }.toList()

    fun parse(message: String): DeviceCommand? {
        val text = withoutCallName(message)
        if (text.length !in 1..4000) return null
        for ((action, rule) in rules) {
            val match = rule.matchEntire(text) ?: rule.matchEntire(text.trimEnd('.', '!', '?', '…')) ?: continue
            return DeviceCommand(action, match.groupValues.getOrNull(1)?.trim().orEmpty())
        }
        return null
    }
}

fun deviceReply(command: DeviceCommand, log: List<PracticeEntry>, legacy: List<String>, lastAnswer: String?,
                lastTask: String?, guides: List<HealthGuide>, day: String): DeviceReply {
    val recent = log.lastOrNull()
    val active = recent?.takeIf { it.status == "active" }
    val title = command.value.trim().removeSurrounding("“", "”").removeSurrounding("\"")
    fun choose(name: String) = "건강 실천에 ${name} 추가해줘"
    val choices = guides.map { choose(it.name) }
    val actions = listOf("오늘 실천을 마쳤어", "오늘 실천은 건너뛸게")
    fun status(): DeviceReply {
        if (active != null) return DeviceReply("지금 고른 실천은 ‘${active.title}’예요. 해봤는지, 오늘은 쉴지 알려 주세요.", log, taskReference = active.title, suggestions = actions)
        if (recent == null) return DeviceReply("오늘 몸 상태에 맞는 실천 하나를 골라 보세요.", log, suggestions = choices)
        val whenClosed = if (recent.closed == day) "오늘" else recent.closed
        val held = recent.status == "held"
        val outcome = if (held) "실천은 건너뛰었어요." else "실천을 마쳤어요."
        return DeviceReply("$whenClosed ‘${recent.title}’ $outcome", log, suggestions = if (held) listOf("더 가볍게 해볼래") + choices else choices)
    }
    return when (command.action) {
        "tasks" -> status()
        "legacy" -> DeviceReply(if (legacy.isEmpty()) "이전 버전에 적어둔 항목이 없어요." else "이전 버전에 따로 적어둔 항목이에요.\n" + legacy.joinToString("\n"), log)
        "add" -> {
            val guide = guides.find { title == it.name || title == it.lighter || title in it.aliases }
                ?: return DeviceReply("건강 실천에는 화면 쉬기나 가벼운 활동처럼 몸을 돌보는 행동을 담아요. 해보고 싶은 걸 골라 주세요.", log, suggestions = choices)
            if (active != null && active.title == title) return status()
            if (active != null) return DeviceReply("지금 ‘${active.title}’ 실천이 있어요. 먼저 마치거나 건너뛴 뒤 새로 고를 수 있어요.", log, taskReference = active.title, suggestions = actions)
            DeviceReply("‘$title’ 실천을 이 기기에 적었어요.", log.takeLast(13) + PracticeEntry(guide.id, title, day), taskReference = title, suggestions = actions)
        }
        "hold", "one", "finish", "done" -> {
            if (active == null) return DeviceReply("지금 진행 중인 건강 실천이 없어요.", log, suggestions = choices)
            if (command.action == "one" && lastTask != active.title || command.action == "done" && title != active.title)
                return DeviceReply("‘${active.title}’ 실천을 말한 건가요? 원하면 아래에서 골라 주세요.", log, taskReference = active.title, suggestions = actions)
            val held = command.action == "hold"
            val outcome = if (held) "오늘은 건너뛰었어요." else "마쳤다고 기록했어요."
            DeviceReply("‘${active.title}’ 실천을 $outcome", log.dropLast(1) + active.copy(status = if (held) "held" else "done", closed = day),
                suggestions = if (held) listOf("더 가볍게 해볼래") else emptyList())
        }
        "snooze" -> if (active == null) status() else DeviceReply("오늘은 이 실천을 다시 묻지 않을게요.", log.dropLast(1) + active.copy(snoozed = day))
        "lighter" -> {
            val guide = guides.find { it.id == recent?.guideId } ?: return status()
            if (active != null) return DeviceReply("지금 고른 실천은 ‘${active.title}’예요. 더 짧게 하고 싶다면 이번 실천을 건너뛰고 다시 골라도 돼요.", log, taskReference = active.title, suggestions = actions)
            DeviceReply("지난번 ‘${recent?.title}’에서 부담을 줄여 ‘${guide.lighter}’부터 해볼까요?", log, suggestions = listOf(choose(guide.lighter)))
        }
        "evidenceSleep", "evidenceEyes", "evidenceMove" -> {
            val guide = guides.find { it.id == command.action.removePrefix("evidence").lowercase() && day in it.reviewed..it.reviewBy }
                ?: return DeviceReply("이 주제의 안내를 다시 확인하고 있어요.", log)
            DeviceReply("${guide.why}\n${guide.publisher} 원문을 ${guide.reviewed}에 확인했어요.", log, source = guide.id)
        }
        "medChange" -> DeviceReply("복용량을 바꾸는 일은 건강 실천에 넣지 않았어요. 변경하기 전에 처방한 의료진이나 약사에게 확인해 주세요.", log)
        "booking" -> DeviceReply("이곳의 예약 가능 시간은 확인할 수 없어요. 지도에서 연락처를 확인해 직접 예약할 수 있어요.", log, map = command.value)
        "emergency" -> DeviceReply("한국에 있다면 지금 119에 전화해 주세요. 해외에 있다면 현지 응급번호로 전화해 주세요.", log, emergency = true)
        "help" -> DeviceReply("연결한 기록과 지금 느끼는 몸 상태를 함께 보고, 오늘 해볼 건강 실천 하나를 고를 수 있어요. 근처 병원 찾기와 답변 공유도 도와요.", log, suggestions = listOf("내 건강 실천 보여줘"))
        "share", "previousShare" -> {
            val content = if (command.action == "share") command.value else lastAnswer
            if (content.isNullOrBlank()) DeviceReply("공유할 답변이 아직 없어요.", log)
            else DeviceReply("공유할 내용을 준비했어요. 받을 앱과 사람을 골라 주세요.", log, shareText = content)
        }
        "skip" -> DeviceReply("그대로 둘게요.", log)
        else -> DeviceReply("웰코는 건강 코치예요. 요즘 일 때문에 수면이나 컨디션이 달라졌다면 같이 살펴볼 수 있어요.", log)
    }
}
