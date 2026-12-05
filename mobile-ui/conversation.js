"use strict";

let phoneThread = [], phoneHome = false, phoneBusy = false, callEpoch = 0, inCall = false, latestHealth = null;
let healthRequest = 0, pendingChat = null;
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
  const box = el("chatHistory");
  box.replaceChildren();
  el("chatWelcome").hidden = phoneThread.length > 0;
  for (const turn of phoneThread) {
    const line = item(box, turn.text);
    line.className = "chat-line " + (turn.role === "user" ? "from-me" : "from-coach");
    if (turn.map) {
      const button = document.createElement("button");
      button.textContent = "주변 병원 지도";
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
  latestHealth = row;
  el("chatHealthStatus").textContent = metrics(row);
  el("chatHealthCard").querySelector("strong").textContent = "연결한 건강 기록";
  el("chatHealthPreview").textContent = metrics(row);
  return row;
}

function mapIntent(text) {
  if (/찾지|보여주지|원하지|필요\s?없/.test(text) || !/근처|주변|가까운|지도|찾아|어디/.test(text)) return null;
  return text.match(/가정의학과|정형외과|이비인후과|산부인과|피부과|정신건강의학과|소아청소년과|내과|치과|안과|병원/)?.[0] || null;
}

async function phoneSend(text) {
  text = text.trim();
  if (!text || phoneBusy) return null;
  const map = mapIntent(text);
  const local = map && (!el("consent").checked || !/컨디션|조언|피곤|수면|통증|증상|아파|어지|숨이|건강 기록|분석/.test(text));
  if (!local && !el("consent").checked) {
    el("chatInput").value = text;
    pendingChat = () => phoneSend(text);
    document.body.classList.add("chat-options-open");
    if (!demo) await showPrivacy();
    status("동의한 뒤 메시지를 보낼 수 있어요.");
    return null;
  }
  phoneBusy = true;
  const userTurn = {role: "user", text};
  phoneThread.push(userTurn);
  el("chatInput").value = "";
  renderPhoneChat();
  try {
    let answer;
    if (local) answer = "지도에서 가까운 " + map + " 위치와 가는 길을 확인하세요.";
    else {
      const row = await refreshPhoneHealth();
      const health = {};
      if (row?.steps != null) health.exercise_data = [{stats: {total_steps: row.steps}}];
      if (row?.sleep != null) health.sleep_data = {duration_minutes: row.sleep};
      if (row) health.date = row.date;
      const result = await api("chat", {message: text, sessionId: session, observationDate: iso(new Date()),
        healthData: row ? health : null});
      if (!el("consent").checked) return null;
      answer = coachText(result.chatResponse);
    }
    phoneThread.push({role: "assistant", text: answer, map});
    phoneThread = phoneThread.slice(-40);
    if (el("consent").checked) await native("saveChat", {items: phoneThread});
    return answer;
  } catch (err) {
    phoneThread = phoneThread.filter(turn => turn !== userTurn);
    el("chatInput").value = text;
    throw err;
  } finally { phoneBusy = false; renderPhoneChat(); }
}

window.endChatCall = function () {
  if (!inCall) return;
  ++callEpoch;
  inCall = false;
  el("callToggle").textContent = "통화";
  el("callState").textContent = "";
  native("stopRecord", {cancel: true}).catch(() => {});
  native("silence").catch(() => {});
  renderPhoneChat();
};

async function phoneCall() {
  if (inCall) { window.endChatCall(); return; }
  if (phoneBusy) return;
  if (!el("consent").checked) {
    pendingChat = () => phoneCall();
    document.body.classList.add("chat-options-open");
    if (!demo) await showPrivacy();
    status("통화를 시작하려면 먼저 전송을 허용해 주세요.");
    return;
  }
  const id = ++callEpoch;
  inCall = true;
  el("callToggle").textContent = "종료";
  renderPhoneChat();
  try {
    while (id === callEpoch && tab === "chat" && !document.hidden) {
      el("callState").textContent = "듣고 있어요";
      const result = await native("record", {conversation: true});
      const phrase = result.text.trim();
      if (id !== callEpoch || !phrase || /^(통화 종료|전화 끊어|통화 끝)[.!]?$/.test(phrase)) break;
      el("callState").textContent = "답변을 기다리고 있어요";
      const reply = await phoneSend(phrase);
      if (id !== callEpoch || !reply) break;
      el("callState").textContent = "먼저봄이 말하고 있어요";
      await native("speakTurn", {text: reply});
    }
  } catch (error) { if (id === callEpoch) status(error.message); }
  finally { if (id === callEpoch) window.endChatCall(); }
}

window.setupPhoneChat = function (data) {
  phoneHome = true;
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
on("chatSleep", () => phoneSend("잠을 설쳤는데 오늘은 어떻게 쉴까?"));
on("chatNearby", () => phoneSend("근처 병원을 찾아줘"));
on("chatHealthCard", () => { document.body.classList.add("chat-options-open"); return refreshPhoneHealth(); });
on("chatOptions", () => { document.body.classList.add("chat-options-open"); return refreshPhoneHealth(); });
on("closeChatOptions", () => { pendingChat = null; document.body.classList.remove("chat-options-open"); });
on("openVoiceJournal", () => show("voice"));
el("callToggle").onclick = () => { status(""); phoneCall().catch(e => status(e.message)); };
document.addEventListener("visibilitychange", () => { if (document.hidden) window.endChatCall(); });
setInterval(() => {
  if (phoneHome && tab === "chat" && !document.hidden && el("chatHealthUse").checked)
    refreshPhoneHealth().catch(() => {});
}, 60_000);
