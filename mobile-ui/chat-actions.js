"use strict";

function withoutCallName(text) {
  return text.trim().replace(/^(?:웰코야|웰시코기야)[\s,.!~…]*|^(?:웰코|웰시코기)[\s,!:]+/, "").trim();
}

function parseDeviceCommand(source, text) {
  text = withoutCallName(text);
  if (!text || text.length > 4000) return null;
  for (const {action, pattern} of source) {
    const match = pattern.exec(text) || pattern.exec(text.replace(/[.!?…]+$/, ""));
    if (match) return {action, value: (match[1] || "").trim()};
  }
  return null;
}

function deviceReply(command, tasks, lastAnswer, lastTask = null) {
  const reply = (text, items = tasks, shareText = null) => ({text, tasks: items, shareText});
  const title = command.value.replace(/\s+/g, " ").trim().replace(/^“(.*)”$|^"(.*)"$/, (_, one, two) => one ?? two);
  const match = tasks.find(task => task.toLowerCase() === title.toLowerCase());
  switch (command.action) {
    case "emergency": return {...reply("한국에 있다면 지금 119에 전화해 주세요. 해외에 있다면 현지 응급번호로 전화해 주세요."), emergency: true};
    case "help": return reply("건강 기록을 함께 보고, 주변 병원을 찾고, 할 일을 적거나 답변을 공유할 수 있어요. ‘할 일에 발표 준비 추가해줘’처럼 말해 보세요.");
    case "tasks": return {...reply(tasks.length ? "남은 할 일이에요.\n" + tasks.join("\n") : "남은 할 일이 없어요."), taskReference: tasks.length === 1 ? tasks[0] : null};
    case "add":
      if (!title || title.length > 120) return reply("할 일 이름을 1자에서 120자 사이로 적어 주세요.");
      if (["그거","그걸","이거","이걸"].includes(title)) return reply("무엇을 적을까요? ‘할 일에 발표 준비 추가해줘’처럼 이름을 말해 주세요.");
      if (match) return {...reply("이미 할 일에 있어요. ‘" + match + "’"), taskReference: match};
      if (tasks.length >= 40) return reply("할 일이 40개 있어요. 끝낸 항목을 먼저 완료해 주세요.");
      return {...reply("할 일에 ‘" + title + "’을 적었어요.", [...tasks, title]), taskReference: title};
    case "one":
    case "done": {
      const target = command.action === "one" ? (tasks.includes(lastTask) ? lastTask : null) : match;
      if (!tasks.length) return reply("남은 할 일이 없어요.");
      if (target) return reply("‘" + target + "’을 완료했어요.", tasks.filter(t => t !== target));
      return reply(command.action === "one" ? "어떤 할 일을 끝냈나요? ‘할 일 완료: 이름’으로 알려 주세요." :
        "목록에서 ‘" + title + "’을 찾지 못했어요. ‘할 일 보여줘’라고 하면 함께 확인할 수 있어요.");
    }
    case "share":
    case "previousShare": {
      const body = command.action === "share" ? command.value : lastAnswer;
      return body ? reply("공유할 내용을 준비했어요. 아래에서 받을 앱과 사람을 골라 주세요.", tasks, body) : reply("공유할 답변이 아직 없어요.");
    }
    case "skip": return reply("요청대로 그대로 두었어요.");
    default: return reply("이 앱에서 대신 전송하거나 결제할 수는 없어요. 보낼 문구나 준비할 내용을 같이 정리할 수 있어요.");
  }
}

function replyForQuestion(answer, question) {
  const brief = /한\s*(?:줄|문장)|(?:시간|장소|이름|숫자|수치|결과|답변?)만|들어\s*(?:줘|주세요)/;
  const preserve = /질문(?:을|으로)?\s*(?:써|만들|추천|작성)|자해|자살|죽고\s*싶|응급|119|숨을\s*못/;
  return brief.test(question) && !preserve.test(question) ? answer.replace(/([.!。…])\s+[^.!?。！？]*[?？]\s*$/, "$1").trim() : answer;
}
