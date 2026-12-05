package com.samsung.health.mysteps.domain

data class DeviceCommand(val action: String, val value: String)
data class DeviceReply(val text: String, val tasks: List<String>, val shareText: String? = null, val emergency: Boolean = false, val taskReference: String? = null)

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

fun deviceReply(command: DeviceCommand, tasks: List<String>, lastAnswer: String?, lastTask: String? = null): DeviceReply {
    fun reply(text: String) = DeviceReply(text, tasks)
    val title = command.value.replace(Regex("\\s+"), " ").trim().removeSurrounding("“", "”").removeSurrounding("\"")
    val match = tasks.firstOrNull { it.equals(title, ignoreCase = true) }
    return when (command.action) {
        "emergency" -> DeviceReply("한국에 있다면 지금 119에 전화해 주세요. 해외에 있다면 현지 응급번호로 전화해 주세요.", tasks, emergency = true)
        "help" -> reply("건강 기록을 함께 보고, 주변 병원을 찾고, 할 일을 적거나 답변을 공유할 수 있어요. ‘할 일에 발표 준비 추가해줘’처럼 말해 보세요.")
        "tasks" -> DeviceReply(if (tasks.isEmpty()) "남은 할 일이 없어요." else "남은 할 일이에요.\n" + tasks.joinToString("\n"), tasks, taskReference = tasks.singleOrNull())
        "add" -> when {
            title.isBlank() || title.length > 120 -> reply("할 일 이름을 1자에서 120자 사이로 적어 주세요.")
            title in setOf("그거", "그걸", "이거", "이걸") -> reply("무엇을 적을까요? ‘할 일에 발표 준비 추가해줘’처럼 이름을 말해 주세요.")
            match != null -> DeviceReply("이미 할 일에 있어요. ‘$match’", tasks, taskReference = match)
            tasks.size >= 40 -> reply("할 일이 40개 있어요. 끝낸 항목을 먼저 완료해 주세요.")
            else -> DeviceReply("할 일에 ‘$title’을 적었어요.", tasks + title, taskReference = title)
        }
        "done", "one" -> {
            val target = if (command.action == "one") lastTask?.takeIf { it in tasks } else match
            when {
                tasks.isEmpty() -> reply("남은 할 일이 없어요.")
                target != null -> DeviceReply("‘$target’을 완료했어요.", tasks - target)
                command.action == "one" -> reply("어떤 할 일을 끝냈나요? ‘할 일 완료: 이름’으로 알려 주세요.")
                else -> reply("목록에서 ‘$title’을 찾지 못했어요. ‘할 일 보여줘’라고 하면 함께 확인할 수 있어요.")
            }
        }
        "share", "previousShare" -> {
            val content = if (command.action == "share") command.value else lastAnswer
            if (content.isNullOrBlank()) reply("공유할 답변이 아직 없어요.")
            else DeviceReply("공유할 내용을 준비했어요. 아래에서 받을 앱과 사람을 골라 주세요.", tasks, content)
        }
        "skip" -> reply("요청대로 그대로 두었어요.")
        else -> reply("이 앱에서 대신 전송하거나 결제할 수는 없어요. 보낼 문구나 준비할 내용을 같이 정리할 수 있어요.")
    }
}
