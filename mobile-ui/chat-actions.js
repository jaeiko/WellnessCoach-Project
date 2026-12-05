"use strict";
function withoutCallName(text) {
  return text.trim().replace(/^(?:웰코야|웰시코기야)[\s,.!~…]*|^(?:웰코|웰시코기)[\s,!:]+/, "").trim();
}
function recordDayOffset(text) {
  const focus = text.replace(/(?:그저께|그제|어제|오늘)(?:의)?\s*(?:값|기록|수치|데이터)?(?:은|는|을|를)?\s*(?:쓰지\s*마|말고|빼고|제외|보지\s*마)/g,"");
  if (/그저께|그제/.test(focus)) return 2;
  return /어제/.test(focus) ? 1 : 0;
}
function parseDeviceCommand(source, text) {
  text=withoutCallName(text);
  if (!text || text.length>4000) return null;
  for (const {action,pattern} of source) {
    const match=pattern.exec(text)||pattern.exec(text.replace(/[.!?…]+$/,""));
    if(match) return {action,value:(match[1]||"").trim()};
  }
  return null;
}
function deviceReply(command, log, legacy, lastAnswer, lastTask, guides, day) {
  const recent=log.at(-1), active=recent?.status==="active"?recent:null;
  const title=command.value.trim().replace(/^“(.*)”$|^"(.*)"$/,(_,a,b)=>a??b);
  const guide=guides.find(g=>[g.name,g.lighter,...g.aliases].includes(title));
  const labels=guides.map(g=>g.name);
  const choose=name=>"건강 실천에 "+name+" 추가해줘";
  const actions=["오늘 실천을 마쳤어","오늘 실천은 건너뛸게"];
  const reply=(text,extra={})=>({text,log,...extra});
  const status=()=>{
    if(active) return reply("지금 고른 실천은 ‘"+active.title+"’예요. 해봤는지, 오늘은 쉴지 알려 주세요.", {taskReference:active.title,suggestions:actions});
    if(recent) {
      const when=recent.closed===day?"오늘":recent.closed;
      return reply(when+" ‘"+recent.title+"’"+(recent.status==="done"?" 실천을 마쳤어요.":" 실천은 건너뛰었어요."),{suggestions:recent.status==="held"?["더 가볍게 해볼래",...labels.map(choose)]:labels.map(choose)});
    }
    return reply("오늘 몸 상태에 맞는 실천 하나를 골라 보세요.",{suggestions:labels.map(choose)});
  };
  const changed=(entry)=>[...log.slice(0,-1),entry];
  switch(command.action) {
    case "tasks": return status();
    case "legacy": return reply(legacy.length?"이전 버전에 따로 적어둔 항목이에요.\n"+legacy.join("\n"):"이전 버전에 적어둔 항목이 없어요.");
    case "add": {
      if(!guide) return reply("건강 실천에는 화면 쉬기나 가벼운 활동처럼 몸을 돌보는 행동을 담아요. 해보고 싶은 걸 골라 주세요.",{suggestions:labels.map(choose)});
      const name=title===guide.lighter||guide.aliases.includes(title)?title:guide.name;
      if(active) return active.title===name?status():reply("지금 ‘"+active.title+"’ 실천이 있어요. 먼저 마치거나 건너뛴 뒤 새로 고를 수 있어요.",{taskReference:active.title,suggestions:actions});
      const entry={guideId:guide.id,title:name,started:day,status:"active",closed:""};
      return reply("‘"+name+"’ 실천을 이 기기에 적었어요.",{log:[...log.slice(-13),entry],taskReference:name,suggestions:actions});
    }
    case "one": case "done": case "finish": case "hold": {
      if(!active) return reply("지금 진행 중인 건강 실천이 없어요.",{suggestions:labels.map(choose)});
      if(command.action==="one"&&lastTask!==active.title || command.action==="done"&&title!==active.title)
        return reply("‘"+active.title+"’ 실천을 말한 건가요? 원하면 아래에서 골라 주세요.",{taskReference:active.title,suggestions:actions});
      const held=command.action==="hold";
      return reply("‘"+active.title+"’ 실천을 "+(held?"오늘은 건너뛰었어요.":"마쳤다고 기록했어요."),{log:changed({...active,status:held?"held":"done",closed:day}),suggestions:held?["더 가볍게 해볼래"]:[]});
    }
    case "snooze":
      return active ? reply("오늘은 이 실천을 다시 묻지 않을게요.",{log:changed({...active,snoozed:day})}) : status();
    case "lighter": {
      if(!recent)return status();
      const g=guides.find(g=>g.id===recent.guideId);if(!g)return status();
      if(active)return reply("지금 고른 실천은 ‘"+active.title+"’예요. 더 짧게 하고 싶다면 이번 실천을 건너뛰고 다시 골라도 돼요.",{taskReference:active.title,suggestions:actions});
      return reply("지난번 ‘"+recent.title+"’에서 부담을 줄여 ‘"+g.lighter+"’부터 해볼까요?",{suggestions:[choose(g.lighter)]});
    }
    case "evidenceSleep": case "evidenceEyes": case "evidenceMove": {
      const g=guides.find(g=>g.id===command.action.slice(8).toLowerCase());
      return g&&g.reviewed<=day&&day<=g.reviewBy?reply(g.why+"\n"+g.publisher+" 원문을 "+g.reviewed+"에 확인했어요.",{source:g.id}):reply("이 주제의 안내를 다시 확인하고 있어요.");
    }
    case "medChange": return reply("복용량을 바꾸는 일은 건강 실천에 넣지 않았어요. 변경하기 전에 처방한 의료진이나 약사에게 확인해 주세요.");
    case "booking": return reply("이곳의 예약 가능 시간은 확인할 수 없어요. 지도에서 연락처를 확인해 직접 예약할 수 있어요.",{map:command.value});
    case "emergency": return reply("한국에 있다면 지금 119에 전화해 주세요. 해외에 있다면 현지 응급번호로 전화해 주세요.",{emergency:true});
    case "help": return reply("연결한 기록과 지금 느끼는 몸 상태를 함께 보고, 오늘 해볼 건강 실천 하나를 고를 수 있어요. 근처 병원 찾기와 답변 공유도 도와요.",{suggestions:["내 건강 실천 보여줘"]});
    case "share": case "previousShare": {
      const body=command.action==="share"?command.value:lastAnswer;
      return body?reply("공유할 내용을 준비했어요. 받을 앱과 사람을 골라 주세요.",{shareText:body}):reply("공유할 답변이 아직 없어요.");
    }
    case "skip": return reply("그대로 둘게요.");
    default: return reply("웰코는 건강 코치예요. 요즘 일 때문에 수면이나 컨디션이 달라졌다면 같이 살펴볼 수 있어요.");
  }
}
function practiceLabel(text) {
  return text.replace(/^건강 실천에 (.+) 추가해줘$/, "$1");
}
function replyForQuestion(answer, question) {
  const brief=/한\s*(?:줄|문장)|(?:시간|장소|이름|숫자|수치|결과|답변?)만|들어\s*(?:줘|주세요)/;
  const preserve=/질문(?:을|으로)?\s*(?:써|만들|추천|작성)|자해|자살|죽고\s*싶|응급|119|숨을\s*못/;
  return brief.test(question)&&!preserve.test(question)?answer.replace(/([.!。…])\s+[^.!?。！？]*[?？]\s*$/,"$1").trim():answer;
}
