"use strict";

let phoneThread = [], phoneHome = false, phoneBusy = false, callEpoch = 0, inCall = false, latestHealth = null;
let healthRequest = 0, pendingChat = null, threadEpoch = 0, phoneThinking = false;
let pocketState={}, pocketQueue=Promise.resolve();
function applyPocket(arg) {
  const epoch=threadEpoch;
  const task=pocketQueue.then(async()=>{
    if(epoch!==threadEpoch)return {};
    if(arg.op==="observe"&&!el("chatHealthUse").checked)return {};
    const result=CoachPocket.run({day:iso(new Date()),...arg,state:pocketState});
    if(result.state && JSON.stringify(result.state)!==JSON.stringify(pocketState)){
      await native("pocket",{state:result.state});if(epoch===threadEpoch)pocketState=result.state;
    }
    return result;
  });
  pocketQueue=task.catch(()=>{});return task;
}
function pocketContext(){
  return CoachPocket.run({op:"context",day:iso(new Date()),state:pocketState,records:el("chatHealthUse").checked,practice:practiceLog.at(-1)}).context;
}
let deviceRules = [], legacyTasks = [], practiceLog = [], guideCards = [], coachStyle = "";
window.clearPhoneThread = function (nextSession) {
  ++threadEpoch;
  phoneThinking = false;
  phoneBusy = false;
  window.endChatCall();
  pendingChat = null;
  phoneThread = [];
  el("chatInput").value = "";
  if (nextSession) session = nextSession;
  renderPhoneChat();
};
window.cancelPendingChat = () => { pendingChat = null; };
window.resumePendingChat = async () => {
  const action = pendingChat;
  pendingChat = null;
  if (action) { document.body.classList.remove("chat-options-open"); await action(); }
};
function fitPhoneChat() {
  if (phoneHome && window.visualViewport) document.body.style.setProperty("--chat-height", Math.round(window.visualViewport.height) + "px");
}
window.visualViewport?.addEventListener("resize", fitPhoneChat);
el("chatInput").onfocus = () => document.body.classList.add("chat-typing");
el("chatInput").onblur = () => document.body.classList.remove("chat-typing");

function renderPhoneChat() {
  const recent = practiceLog.at(-1), today = iso(new Date());
  const due = !phoneBusy && !inCall && recent?.status === "active" && recent.started < today && recent.snoozed !== today;
  el("practiceCheckin").hidden = !due;
  if (due) el("practiceCheckinTitle").textContent = recent.started + "에 고른 ‘" + recent.title + "’, 어땠어요?";
  const box = el("chatHistory");
  box.replaceChildren();
  el("chatThinking").hidden = !phoneThinking;
  el("chatWelcome").hidden = phoneThread.length > 0;
  for (const turn of phoneThread) {
    const line = item(box, turn.text);
    line.className = "chat-line " + (turn.role === "user" ? "from-me" : "from-coach");
    if (turn.role === "assistant") {
      const label = document.createElement("div");
      label.className = "chat-speaker";
      const avatar = document.createElement("img");
      avatar.src = "corgi_face.webp"; avatar.alt = ""; avatar.width = 28; avatar.height = 28;
      label.append(avatar, document.createTextNode("웰코"));
      line.prepend(label);
    }
    const guide = guideCards.find(g => g.id === turn.source);
    if (guide) {
      const source = document.createElement("button");
      source.textContent = guide.publisher + " 원문";
      source.onclick = () => native("open", {url:guide.url}).catch(e => status(e.message));
      line.append(source);
    }
    if (turn === phoneThread.at(-1) && turn.suggestions?.length && !phoneBusy && !inCall) {
      const options = document.createElement("div");
      options.className = "practice-options";
      for (const choice of turn.suggestions) {
        const pick = document.createElement("button");
        pick.textContent = practiceLabel(choice);
        pick.onclick = () => phoneSend(choice).catch(e => status(e.message));
        options.append(pick);
      }
      line.append(options);
    }
    if (turn.emergency) {
      const dial = document.createElement("button");
      dial.textContent = "한국 119 전화 열기";
      dial.onclick = () => native("emergencyDial").catch(e => status(e.message));
      line.append(dial);
    }
    if (turn.shareText) {
      const share = document.createElement("button");
      share.textContent = "공유할 앱 선택";
      share.onclick = () => native("shareText", {text: turn.shareText}).catch(e => status(e.message));
      line.append(share);
    }
    if (turn.map) {
      const button = document.createElement("button");
      button.textContent = ["헬스장","보건소","건강센터"].includes(turn.map) ? "주변 "+turn.map+" 지도" : "주변 병원 지도";
      button.onclick = () => native("open", {url: "https://www.google.com/maps/search/?api=1&query=" +
        encodeURIComponent("내 근처 " + turn.map)}).catch(e => status(e.message));
      line.append(button);
    }
  }
  box.scrollTop = box.scrollHeight;
  el("chatSend").disabled = phoneBusy || inCall || !el("chatInput").value.trim();
  el("callToggle").disabled = phoneBusy && !inCall;
}

async function refreshPhoneHealth() {
  const id = ++healthRequest;
  if (!el("chatHealthUse").checked) {
    latestHealth = null;
    el("chatHealthCard").querySelector("strong").textContent = "건강 앱 연결";
    el("chatHealthPreview").textContent = "걸음과 수면 중 함께 볼 기록을 골라요.";
    el("chatHealthStatus").textContent = "건강 앱에서 허용한 항목만 함께 봐요.";
    return null;
  }
  const row = await native("chatToday");
  if (id !== healthRequest || !el("chatHealthUse").checked) return null;
  latestHealth = row?.date === iso(new Date()) ? row : null;
  if (!latestHealth) {
    el("chatHealthStatus").textContent = el("chatHealthPreview").textContent = "오늘 확인된 기록이 없어요.";
    return null;
  }
  el("chatHealthStatus").textContent = metrics(row);
  el("chatHealthCard").querySelector("strong").textContent = "연결한 건강 기록";
  el("chatHealthPreview").textContent = metrics(row);
  return row;
}

function mapIntent(text) {
  if (/말고|싫|찾지|보여주지|원하지|필요\s?없/.test(text) || !/근처|주변|가까운|지도|찾아|어디/.test(text)) return null;
  return text.match(/가정의학과|정형외과|이비인후과|산부인과|피부과|정신건강의학과|소아청소년과|내과|치과|안과|병원|보건소|건강센터|헬스장/)?.[0] || null;
}

async function phoneSend(text) {
  text = text.trim();
  if (!text || phoneBusy) return null;
  if (text.length > 4000) throw new Error("내용이 길어요. 4000자 안에서 나눠 말해 주세요.");
  const epoch = threadEpoch;
  const command = parseDeviceCommand(deviceRules, text);
  const map = mapIntent(text);
  const pocket = CoachPocket.run({op:"turn",text,day:iso(new Date()),state:pocketState,records:el("chatHealthUse").checked});
  const local = pocket.text || command || (map && !/컨디션|조언|피곤|수면|통증|증상|아파|아픈|어지|숨이|가슴|다쳤|피가|건강 기록|분석/.test(text));
  if (!local && !el("consent").checked) {
    el("chatInput").value = text;
    pendingChat = () => phoneSend(text);
    document.body.classList.add("chat-options-open");
    if (!demo) await showPrivacy();
    status("동의한 뒤 메시지를 보낼 수 있어요.");
    return null;
  }
  phoneBusy = true;
  phoneThinking = !local;
  const allowRecords = el("chatHealthUse").checked;
  const eligibleHistory = hasReading => phoneThread.filter(t => t !== userTurn && !t.onDevice && (hasReading && el("chatHealthUse").checked && allowRecords || t.withRecords === false)).slice(-10).map(t => ({role:t.role,text:t.text.slice(0,4000)}));
  const userTurn = {role: "user", text, onDevice: Boolean(local), withRecords: allowRecords};
  phoneThread.push(userTurn);
  el("chatInput").value = "";
  renderPhoneChat();
  try {
    let answer, shareText = null, emergency = false, taskReference = null, place = map, suggestions = [], source = null;
    if(pocket.text) {
      if(allowRecords && /문진|건강\s*(?:요약|분석)/.test(text)){
        const rows=await native("week",{end:iso(new Date())}).catch(()=>[]);
        for(const row of Array.isArray(rows)?rows:[]){
          if(epoch!==threadEpoch || !el("chatHealthUse").checked)break;
          await applyPocket({op:"observe",day:row.date,row:{...row,source:"Apple 건강"},records:true});
        }
      }
      const result=await applyPocket({op:"turn",text,records:el("chatHealthUse").checked});
      answer=result.text;shareText=result.shareText||null;suggestions=result.suggestions||[];
    } else if (command?.action === "factSteps" || command?.action === "factSleep") {
      const date = new Date();
      date.setDate(date.getDate() - recordDayOffset(text));
      const day = iso(date), requestVersion = healthRequest;
      const steps = command.action === "factSteps";
      const row = allowRecords ? await native("chatToday", {date:day}) : null;
      if (epoch !== threadEpoch) return null;
      const attached = allowRecords && el("chatHealthUse").checked && requestVersion === healthRequest;
      if (!attached) answer = "기록 사용이 꺼져 있어요. 함께 볼 기록은 ‘기록 연결’에서 고를 수 있어요.";
      else {
        const n = row?.date === day ? row[steps ? "steps" : "sleep"] : null;
        answer = !Number.isInteger(n) || n < 0 ? day + "에 확인된 " + (steps ? "걸음" : "수면") + " 기록이 없어요." :
          steps ? (/숫자로만/.test(text) ? String(n) : n.toLocaleString("ko-KR")+"걸음이에요.") : Math.floor(n/60)+"시간 "+n%60+"분이에요.";
      }
    } else if (command) {
      const last = phoneThread.findLast(t => t.role === "assistant");
      const result = deviceReply(command, practiceLog, legacyTasks, last?.shareText || last?.text, last?.taskReference, guideCards, iso(new Date()));
      if (result.log !== practiceLog) {
        await native("practiceLog", {items:result.log});
        practiceLog = result.log;
      }
      answer = result.text;
      shareText = result.shareText || null;
      emergency = Boolean(result.emergency);
      taskReference = result.taskReference || null;
      place = result.map || null;
      suggestions = result.suggestions || [];
      source = result.source || null;
    } else if (local) answer = "지도에서 가까운 " + map + " 위치와 가는 길을 확인하세요.";
    else {
      const date = new Date();
      date.setDate(date.getDate() - recordDayOffset(text));
      const day = iso(date), useHealth = el("chatHealthUse").checked, atHealthRequest = healthRequest;
      const reading = !useHealth ? null : day === iso(new Date()) ? refreshPhoneHealth() : native("chatToday", {date: day});
      let row = await Promise.resolve(reading).catch(() => {
        status("건강 기록을 읽지 못해 대화만 보낼게요.");
        return null;
      });
      if (epoch !== threadEpoch || !el("consent").checked) return null;
      if (!el("chatHealthUse").checked || row?.date !== day || (day !== iso(new Date()) && atHealthRequest !== healthRequest)) row = null;
      const history = eligibleHistory(Boolean(row));
      if(row)await applyPocket({op:"observe",day:row.date,row:{...row,source:"Apple 건강"},records:true});
      const health = {};
      if (row?.steps != null) health.exercise_data = [{stats: {total_steps: row.steps}}];
      if (row?.sleep != null) health.sleep_data = {duration_minutes: row.sleep};
      if (row) health.date = row.date;
      const tool = /설문/.test(text) || (/뉴스|날씨|유튜브|참고\s?자료/.test(text) && /건강|수면|운동|산책|미세먼지|식사|마음|영양|휴식/.test(text)) ||
        /^(?:(?:오늘|어제|내|건강|하루|활동|기록|데이터|전체|좀)(?:의|을|를)?\s*)*분석(?:\s*해\s*(?:줘요?|주세요|줄래요?)?)?[.!? ]*$/.test(text);
      if (demo || tool) {
        const result = await api("chat", {message: text, sessionId: session + (row ? "_with_records" : "_without_records"), observationDate: day, healthData: row ? health : null, coachContext:pocketContext()});
        answer = coachText(result.chatResponse);
      } else {
        const context = coachStyle + (row ? "" : "\n이 날짜에 새로 확인한 기기 측정값은 없어요. 과거 수치를 현재 값으로 말하지 않아요.") + "\n지금 묻는 일부터 답해요. 정정한 내용은 앞선 말보다 우선해요. 건강을 묻지 않으면 측정값이나 설문을 언급하지 않아요.\n" +
          (row ? "사용자가 이번 대화에 연결한 기록: " + JSON.stringify(health) + "\n" : "");
        const prompt = context + "질문: " + text;
        const payload = {context:pocketContext(),kind: /들어\s*(?:줘|주세요)/.test(text) ? "listen" : "reflect",
          text: prompt.length <= 4000 ? prompt : text,
          history: prompt.length <= 4000 ? history : [{role:"user",text:context.slice(0,4000)}, ...history.slice(-9)]};
        answer = coachText((await api("reflection", payload)).text);
      }
      answer = replyForQuestion(answer, text);
      if (!el("consent").checked) return null;
    }
    if (epoch !== threadEpoch) return null;
    phoneThread.push({role: "assistant", text: answer, map: place, shareText, emergency, onDevice: Boolean(local), withRecords: allowRecords,
      taskReference, suggestions, source});
    phoneThread = phoneThread.slice(-40);
    if (el("consent").checked) {
      try { await native("saveChat", {items: phoneThread, session}); }
      catch (e) { if (epoch === threadEpoch) status("답변은 도착했지만 이 기기에 대화를 저장하지 못했어요."); }
    }
    return answer;
  } catch (err) {
    if (epoch !== threadEpoch) return null;
    phoneThread = phoneThread.filter(turn => turn !== userTurn);
    el("chatInput").value = text;
    throw err;
  } finally {
    if (epoch === threadEpoch) { phoneBusy = false; phoneThinking = false; renderPhoneChat(); }
  }
}

window.welcoVoicePayload=async function(){
  await pocketQueue;
  if(el("chatHealthUse").checked){
    const row=await refreshPhoneHealth().catch(()=>null);
    if(row && el("chatHealthUse").checked)await applyPocket({op:"observe",day:row.date,row:{...row,source:"Apple 건강"},records:true});
  }
  const shared=el("chatHealthUse").checked;
  return {context:pocketContext(),history:phoneThread.filter(t=>!t.onDevice&&(shared||t.withRecords===false)).slice(-10).map(t=>({role:t.role,text:t.text.slice(0,4000)}))};
};
window.welcoVoiceTurn=async function(user,coach,interrupted){
  if(!el("consent").checked)return;
  const records=el("chatHealthUse").checked;
  if(user?.trim())phoneThread.push({role:"user",text:user.trim(),withRecords:records});
  if(coach?.trim())phoneThread.push({role:"assistant",text:coach.trim()+(interrupted?" …":""),withRecords:records});
  const epoch=threadEpoch;
  const memo=user?.trim()&&!interrupted?await applyPocket({op:"spoken",text:user.trim(),records}):null;
  if(epoch!==threadEpoch||!el("consent").checked)return;
  if(memo?.text)phoneThread.push({role:"assistant",text:memo.text,onDevice:true,withRecords:records});
  phoneThread=phoneThread.slice(-40);renderPhoneChat();await native("saveChat",{items:phoneThread,session});
};
window.welcoVoiceEnded=function(){inCall=false;el("callToggle").textContent="통화";el("callState").textContent="";renderPhoneChat();};
window.endChatCall=function(){if(inCall){window.welcoVoiceEnded();native("liveClose").catch(()=>{});}};
async function phoneCall(){
  if(inCall){window.endChatCall();return;}
  if(phoneBusy)return;
  if(!el("consent").checked){pendingChat=()=>phoneCall();document.body.classList.add("chat-options-open");if(!demo)await showPrivacy();status("실시간 통화에는 음성 전송 허용이 필요해요.");return;}
  inCall=true;el("callToggle").textContent="종료";el("callState").textContent="웰코와 통화 중";renderPhoneChat();
  try{await native("liveOpen");}catch(e){window.welcoVoiceEnded();throw e;}
}

window.setupPhoneChat = function (data) {
  phoneHome = true;
  pocketState=data.pocket||{};
  deviceRules = (data.commandRules || "").split(/\r?\n/).filter(s => s && !s.startsWith("#")).map(row => {
    const [action, pattern] = row.split("\t");
    return {action, pattern: new RegExp("^(?:" + pattern + ")$")};
  });
  legacyTasks = data.tasks || [];
  practiceLog = data.practiceLog || [];
  guideCards = data.guideCards || [];
  coachStyle = data.coachStyle || "";
  fitPhoneChat();
  phoneThread = (data.chatThread || []).filter(t => typeof t.text === "string" && ["user","assistant"].includes(t.role));
  el("chatHealthUse").checked = Boolean(data.chatHealth);
  el("chatOptions").textContent = data.chatHealth ? "연결한 기록" : "기록 연결";
  el("chatHealthOptions").hidden = false;
  renderPhoneChat();
  refreshPhoneHealth().catch(e => status(e.message));
};
el("chatHealthUse").onchange = async () => {
  const enabled = el("chatHealthUse").checked;
  try {
    await native("chatHealth", {enabled});
    if(!enabled){window.endChatCall();await applyPocket({op:"eraseReadings"});}
    el("chatOptions").textContent = enabled ? "연결한 기록" : "기록 연결";
    await refreshPhoneHealth();
  } catch (e) { el("chatHealthUse").checked = !enabled; status(e.message); }
};
el("chatInput").oninput = () => { el("chatSend").disabled = phoneBusy || inCall || !el("chatInput").value.trim(); };
el("chatInput").onkeydown = (event) => {
  if (event.key === "Enter" && !event.isComposing && !inCall) {
    event.preventDefault(); phoneSend(el("chatInput").value).catch(e => status(e.message));
  }
};
on("chatSend", () => phoneSend(el("chatInput").value));
on("interruptCall", () => { el("interruptCall").hidden = true; return native("silence"); });
on("practiceDone", () => phoneSend("오늘 실천을 마쳤어"));
on("practiceHeld", () => phoneSend("오늘 실천은 건너뛸게"));
on("practiceLater", () => phoneSend("실천 확인은 오늘은 묻지 마"));
document.addEventListener("visibilitychange", () => { if (!document.hidden && phoneHome) renderPhoneChat(); });
on("chatTasks", () => phoneSend("내 건강 실천 보여줘"));
on("chatSleep", () => phoneSend("잠을 설쳤는데 오늘은 어떻게 쉴까?"));
on("chatNearby", () => phoneSend("근처 병원을 찾아줘"));
on("chatHealthCard", () => { document.body.classList.add("chat-options-open"); return refreshPhoneHealth(); });
on("openCheckup", () => {document.body.classList.remove("chat-options-open");return phoneSend("공통 검진 문진표 작성해줘");});
on("chatOptions", () => { document.body.classList.add("chat-options-open"); return refreshPhoneHealth(); });
on("closeChatOptions", () => { pendingChat = null; document.body.classList.remove("chat-options-open"); });
on("openVoiceJournal", () => show("voice"));
el("callToggle").onclick = () => { status(""); phoneCall().catch(e => status(e.message)); };

setInterval(() => {
  if (phoneHome && tab === "chat" && !document.hidden && el("chatHealthUse").checked)
    refreshPhoneHealth().catch(() => {});
}, 60_000);
