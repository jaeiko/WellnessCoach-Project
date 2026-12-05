"use strict";
const el = (id) => document.getElementById(id);
const pending = new Map();
let serial = 0;
function native(action, data = {}) {
  const id = ++serial;
  const message = { id, action, data };
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject });
    try {
      if (window.webkit?.messageHandlers?.wellness)
        window.webkit.messageHandlers.wellness.postMessage(message);
      else window.Wellness.postMessage(JSON.stringify(message));
    } catch (error) {
      pending.delete(id);
      reject(error);
    }
  });
}
window.wellnessReply = (id, value, error) => {
  const call = pending.get(id);
  if (!call) return;
  pending.delete(id);
  if (error) call.reject(new Error(error));
  else call.resolve(value);
};
const today = new Date();
function iso(d) {
  return [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, "0"),
    String(d.getDate()).padStart(2, "0"),
  ].join("-");
}
function offset(day, n) {
  const d = new Date(day + "T12:00:00");
  d.setDate(d.getDate() + n);
  return iso(d);
}
const status = (message) => {
  el("status").textContent = message;
};
const item = (target, text) => {
  const div = document.createElement("div");
  div.className = "item";
  div.textContent = text;
  target.append(div);
  return div;
};
function coachText(text) {
  return text.replace(/^[ \t]*(?:[•●▪]|[-*](?=\s)|#{1,6}(?=\s))[ \t]*/gm, "")
    .replace(/\*\*([^*\n]+)\*\*/g, "$1").trim();
}
function on(id, callback) {
  el(id).addEventListener("click", async (event) => {
    const button = event.currentTarget;
    if (button.dataset.running) return;
    button.dataset.running = "true";
    try {
      status("");
      await callback();
    } catch (e) {
      status(e.message || "요청을 완료하지 못했어요.");
    } finally {
      delete button.dataset.running;
    }
  });
}
let entries = {},
  habits = [],
  tab = "journal",
  selected,
  demo,
  recording = null,
  turns = [],
  voiceEpoch = 0,
  timer;
const drafts = new Map();
let session =
  "session_" + Array.from(crypto.getRandomValues(new Uint32Array(4))).join("_");
let booking = null;
let weekly = [],
  weekVersion = 0,
  diaryVersion = 0,
  deleteArmed = false;
function capture() {
  return {
    text: el("diary").value,
    energy: el("energy").value,
    tags: el("tags")
      .value.split(",")
      .map((x) => x.trim())
      .filter(Boolean),
  };
}
function loadEntry() {
  const entry = drafts.get(selected) || entries[selected] || {};
  el("date").value = selected;
  el("diary").value = entry.text || "";
  el("tags").value = (entry.tags || []).join(", ");
  el("energy").value = entry.energy || "";
  deleteArmed = false;
  el("delete").textContent = "일기 삭제";
  diaryVersion++;
}
function remember() {
  drafts.set(selected, capture());
  diaryVersion++;
  deleteArmed = false;
  el("delete").textContent = "일기 삭제";
}
["diary", "tags", "energy"].forEach((id) =>
  el(id).addEventListener("input", remember),
);
async function show(name) {
  if (recording) await native("stopRecord", { cancel: true });
  if (name !== "voice") await native("silence");
  if (name !== "care") closePreview();
  if (name !== "chat") { window.endChatCall?.(); window.cancelPendingChat?.(); }
  el("chatHealthOptions").hidden = name !== "chat";
  document.body.classList.toggle("chat-open", name === "chat");
  document.body.classList.remove("chat-options-open");
  el("chatTools").hidden = name !== "chat";
  tab = name;
  for (const btn of document.querySelectorAll("[data-tab]")) {
    const active = btn.dataset.tab === tab;
    btn.setAttribute("aria-current", String(active));
    el(btn.dataset.tab).hidden = !active;
  }
  if (name === "week" || name === "journal") await refresh();
}
for (const btn of document.querySelectorAll("[data-tab]"))
  btn.onclick = () => show(btn.dataset.tab).catch((e) => status(e.message));
el("date").onchange = async () => {
  const day = el("date").value;
  if (!day || day > iso(new Date())) {
    el("date").value = selected;
    return;
  }
  selected = day;
  loadEntry();
  try {
    await refresh();
  } catch (e) {
    status(e.message);
  }
};
function metrics(row) {
  return [
    row.steps == null ? "걸음 미기록" : row.steps.toLocaleString() + "걸음",
    row.sleep == null
      ? "수면 미기록"
      : "수면 " +
        Math.floor(row.sleep / 60) +
        "시간 " +
        (row.sleep % 60) +
        "분",
  ].join(", ");
}
async function refresh() {
  const version = ++weekVersion,
    day = selected;
  const rows = await native("week", { end: day });
  if (version !== weekVersion || day !== selected) return;
  weekly = rows;
  el("metric").textContent = metrics(rows[rows.length - 1] || {});
  if (!drafts.has(day) && !entries[day]?.energy)
    el("energy").value = rows[rows.length - 1]?.energy || "";
  el("range").textContent = offset(day, -6) + " ~ " + day;
  el("days").textContent = "";
  const recorded = rows.filter(
    (row) =>
      row.steps != null || row.sleep != null || row.energy || entries[row.date],
  ).length;
  el("coverage").textContent =
    "기기 기록이나 내 기록이 있는 날 " + recorded + "/7일";
  const counts = new Map();
  for (const row of rows) {
    const entry = entries[row.date] || {},
      mood = entry.energy || row.energy;
    item(
      el("days"),
      row.date + "\n" + metrics(row) + (mood ? ", " + mood : ""),
    );
    for (const tag of new Set(entry.tags || [])) {
      if (!mood) continue;
      const tally = counts.get(tag) || [0, 0];
      tally[0]++;
      if (mood === "가뿐해요") tally[1]++;
      counts.set(tag, tally);
    }
  }
  const best = [...counts.entries()].sort((a, b) => b[1][0] - a[1][0])[0];
  el("pattern").textContent = best
    ? best[0] +
      "와 컨디션을 함께 남긴 " +
      best[1][0] +
      "일 중 " +
      best[1][1] +
      "일에 ‘가뿐해요’를 골랐어요."
    : "활동 태그와 컨디션을 함께 남기면 이곳에서 돌아볼 수 있어요.";
  renderHabits();
}
async function askCoach(message) {
  if (!message.trim())
    throw new Error("질문이나 설문 답변을 먼저 입력해주세요.");
  const row = weekly.find((r) => r.date === selected);
  const healthData = { date: selected };
  if (row?.steps != null)
    healthData.exercise_data = [{ stats: { total_steps: row.steps } }];
  if (row?.sleep != null)
    healthData.sleep_data = { duration_minutes: row.sleep };
  const day = selected;
  const answer = await api("chat", { message, healthData, sessionId: session });
  item(el("chatAnswers"), day + "\n" + message + "\n" + coachText(answer.chatResponse));
}
on("ask", () => askCoach(el("question").value.trim()));
on("survey", () => askCoach("설문 다시 보기"));
on("answerSurvey", () => {
  const answer = el("question").value.trim();
  if (!answer) throw new Error("답변을 먼저 입력해주세요.");
  return askCoach("설문 답변: " + answer);
});
function requireConsent() {
  if (!el("consent").checked)
    throw new Error("아래에서 서버 전송에 동의한 뒤 이용해주세요.");
}
window.resetSharing = function (nextSession) {
  el("consent").checked = false;
  if (document.body.classList.contains("phone-chat")) window.clearPhoneThread?.(nextSession);
};
async function api(route, payload) {
  requireConsent();
  try {
    return await native("api", { route, payload });
  } catch (error) {
    if (error.message.includes("다시 동의")) el("consent").checked = false;
    throw error;
  }
}
let privacyInfo = null;
async function showPrivacy() {
  privacyInfo = await native("disclosure");
  el("processor").textContent = "선택한 내용을 " + privacyInfo.provider + "에 보내요." +
    (privacyInfo.media ? " " + privacyInfo.media : "") +
    (privacyInfo.geminiCache ? " 참고 자료를 찾을 때는 Google Gemini에도 질문을 보내요." : "");
  el("policyLink").hidden = !privacyInfo.policyUrl;
  el("acceptSharing").hidden = el("consent").checked;
  el("privacyPanel").hidden = false;
  el("privacyPanel").scrollIntoView();
}
on("readPrivacy", showPrivacy);
on("closePrivacy", () => { el("privacyPanel").hidden = true; window.cancelPendingChat?.(); });
on("policyLink", () => native("open", {url: privacyInfo.policyUrl}));
on("acceptSharing", async () => {
  await native("consent", {allow: true, version: privacyInfo.version});
  el("consent").checked = true;
  el("privacyPanel").hidden = true;
  if (tab === "chat") await window.resumePendingChat?.();
});
el("consent").onchange = async () => {
  try {
    if (!el("consent").checked) window.endChatCall?.();
    if (el("consent").checked && !demo) {
      el("consent").checked = false;
      await showPrivacy();
    } else {
      const allowed = el("consent").checked;
      if (!allowed && document.body.classList.contains("phone-chat")) window.clearPhoneThread?.();
      const result = await native("consent", {allow: allowed});
      if (!allowed && result?.session) session = result.session;
      if (el("consent").checked && tab === "chat") await window.resumePendingChat?.();
    }
  } catch (e) { el("consent").checked = false; status(e.message); }
};

on("save", async () => {
  const day = selected,
    entry = capture(),
    draft = drafts.get(day);
  if (!entry.text.trim() && !entry.energy && !entry.tags.length)
    throw new Error("저장할 내용을 입력해주세요.");
  await native("saveDay", { date: day, entry });
  entries[day] = entry;
  if (draft === drafts.get(day)) drafts.delete(day);
  status("저장했어요.");
  await refresh();
});
on("discard", async () => {
  drafts.delete(selected);
  loadEntry();
  await refresh();
  status("저장된 기록으로 돌아왔어요.");
});
on("delete", async () => {
  if (!deleteArmed) {
    deleteArmed = true;
    el("delete").textContent = "삭제 확인";
    status("한 번 더 눌러 이 날짜의 일기와 컨디션을 삭제하세요.");
    return;
  }
  const day = selected;
  const draft = drafts.get(day);
  await native("saveDay", { date: day, entry: null });
  delete entries[day];
  if (draft === drafts.get(day)) drafts.delete(day);
  if (selected === day) loadEntry();
  await refresh();
  status("삭제했어요.");
});
on("draft", async () => {
  const day = selected,
    version = diaryVersion,
    text = el("diary").value.trim();
  if (!text) throw new Error("먼저 말하거나 글을 입력해주세요.");
  const result = await api("reflection", {
    kind: "journal",
    text,
    history: [],
  });
  if (day !== selected || version !== diaryVersion) return;
  el("diary").value = coachText(result.text);
  remember();
  status(
    demo
      ? "데모 초안이에요. 편집 후 저장하세요."
      : "초안을 확인하고 저장하세요.",
  );
});
async function dictate(id, button) {
  if (recording) {
    await native("stopRecord", { cancel: false });
    return;
  }
  const day = selected,
    epoch = voiceEpoch;
  await native("silence");
  recording = id;
  const original = el(button).textContent;
  el(button).textContent = "녹음 마치기";
  try {
    const result = await native("record");
    if (
      result.text &&
      day === selected &&
      (id === "diary"
        ? tab === "journal"
        : tab === "voice" && epoch === voiceEpoch)
    ) {
      el(id).value = (el(id).value + " " + result.text).trim().slice(0, 4000);
      if (id === "diary") remember();
    }
  } finally {
    recording = null;
    el(button).textContent = original;
  }
}
// The stop button must remain usable while a recording promise is pending.
for (const [button, id] of [
  ["recordDiary", "diary"],
  ["recordVoice", "utterance"],
]) {
  el(button).onclick = () =>
    dictate(id, button).catch((e) => status(e.message));
}
function renderHabits() {
  const active = habits.find((h) => !h.closed);
  el("activeHabit").textContent = active
    ? active.title +
       "\n" +
      active.start +
      "부터 " +
      active.days.length +
      "/7일 실천"
    : "진행 중인 실험이 없어요.";
  el("pastHabits").textContent = "";
  const closed = habits.filter((h) => h.closed);
  closed
    .slice(-3)
    .forEach((h) =>
      item(
        el("pastHabits"),
        h.title +
           "\n" +
          h.days.length +
          "/7일 완료" +
          (h.summary ?  "\n" + h.summary : ""),
      ),
    );
  el("repeatHabit").hidden = !!active || !closed.length;
  el("startHabit").disabled = !!active;
  el("finishHabit").disabled = !active;
  const now = iso(new Date());
  el("markHabit").disabled =
    !active || now < active.start || now > offset(active.start, 6);
  el("markHabit").textContent = active?.days.includes(now)
    ? "오늘 표시 취소"
    : "오늘 실천 표시";
}
async function updateHabits(next) {
  await native("habits", { items: next });
  habits = next;
  renderHabits();
}
on("startHabit", async () => {
  const title = el("habit").value.trim();
  if (!title) throw new Error("실험할 행동을 입력해주세요.");
  await updateHabits([
    ...habits,
    { title, start: iso(new Date()), days: [], closed: false },
  ]);
  el("habit").value = "";
});
on("markHabit", async () => {
  const now = iso(new Date());
  await updateHabits(
    habits.map((h) =>
      h.closed
        ? h
        : {
            ...h,
            days: h.days.includes(now)
              ? h.days.filter((d) => d !== now)
              : [...h.days, now],
          },
    ),
  );
});
on("finishHabit", async () => {
  const active = habits.find((h) => !h.closed);
  if (!active) return;
  const last = offset(active.start, 6),
    now = iso(new Date());
  const rows = await native("week", { end: last < now ? last : now });
  const moods = rows.filter(
    (row) =>
      active.days.includes(row.date) &&
      (entries[row.date]?.energy || row.energy),
  );
  const good = moods.filter(
    (row) => (entries[row.date]?.energy || row.energy) === "가뿐해요",
  ).length;
  const summary = moods.length
    ? "실천하고 컨디션을 남긴 " +
      moods.length +
      "일 중 가뿐한 날 " +
      good +
      "일"
    : "실천일에 함께 남긴 컨디션 기록이 없어요.";
  await updateHabits(
    habits.map((h) => (h === active ? { ...h, closed: true, summary } : h)),
  );
});
on("repeatHabit", async () => {
  const previous = habits[habits.length - 1];
  if (previous?.closed)
    await updateHabits([
      ...habits,
      {
        title: previous.title,
        start: iso(new Date()),
        days: [],
        closed: false,
      },
    ]);
});
on("health", async () => {
  await native("health");
  await refresh();
});
function stopVoice(clear) {
  voiceEpoch++;
  clearTimeout(timer);
  timer = null;
  native("silence").catch(() => {});
  if (recording === "utterance")
    native("stopRecord", { cancel: true }).catch(() => {});
  if (clear) {
    turns = [];
    el("turns").textContent = "";
    el("utterance").value = "";
  }
}
on("sendVoice", async () => {
  requireConsent();
  const text = el("utterance").value.trim();
  if (!text) throw new Error("먼저 이야기를 남겨주세요.");
  if (!timer)
    timer = setTimeout(() => {
      stopVoice(false);
      status(
        "3분이 지났어요. 내가 한 말을 일기로 옮기거나 대화를 끝낼 수 있어요.",
      );
      el("sendVoice").disabled = true;
    }, 180000);
  const epoch = voiceEpoch;
  const result = await api("reflection", {
    kind: el("style").value,
    text,
    history: turns.slice(-10),
  });
  if (epoch !== voiceEpoch) return;
  const reply = coachText(result.text);
  turns.push({ role: "user", text }, { role: "assistant", text: reply });
  item(el("turns"), "나\n" + text);
  item(el("turns"), "웰코\n" + reply);
  el("utterance").value = "";
  if (result.urgent) {
    el("sendVoice").disabled = true;
    stopVoice(false);
  }
  if (tab === "voice") await native("speak", { text: reply });
});
on("silence", () => native("silence"));
on("endVoice", async () => {
  stopVoice(true);
  el("sendVoice").disabled = false;
  status("대화를 종료했어요.");
});
on("toDiary", async () => {
  const lines = turns.filter((t) => t.role === "user").map((t) => t.text);
  if (!lines.length) throw new Error("일기로 옮길 발언이 없어요.");
  await show("journal");
  el("diary").value = [el("diary").value, ...lines]
    .filter(Boolean)
    .join("\n")
    .slice(0, 4000);
  remember();
  stopVoice(true);
  el("sendVoice").disabled = false;
  status("내 발언을 옮겼어요. 확인 후 저장하세요.");
});
async function slots() {
  const response = await api("appointments", { action: "list" });
  const target = el("slots");
  target.textContent = "";
  if (!response.slots.length)
    item(target, "현재 예약할 수 있는 제휴 상담 일정이 없어요.");
  for (const slot of response.slots) {
    const card = item(
      target,
      slot.name +
         "\n" +
        slot.qualification +
        "\n" +
        new Date(slot.start).toLocaleString("ko-KR") +
        (slot.mine ? " (내 예약)" : ""),
    );
    for (const action of slot.mine ? ["join", "cancel"] : ["book"]) {
      const b = document.createElement("button");
      b.textContent = {
        book: "이 시간 예약",
        cancel: "예약 취소",
        join: "통화 연결",
      }[action];
      card.append(b);
      b.onclick = async () => {
        b.disabled = true;
        try {
          if (action === "book") {
            booking = { slot: slot.id, note: el("note").value.trim() };
            el("summarySlot").textContent =
              slot.name +  "\n" + new Date(slot.start).toLocaleString("ko-KR");
            el("previewNote").textContent = booking.note
              ?  "상담사에게 보낼 메모\n" + booking.note
              : "공유할 메모 없음";
            el("confirmSlot").hidden = false;
            el("bookSlot").focus();
            return;
          }
          const result = await api("appointments", { action, slot: slot.id });
          if (action === "join") {
            if (result.demo)
              status("연습 예약이에요. 실제 통화는 제휴 일정에서 연결돼요.");
            else await native("open", { url: result.joinUrl });
          } else {
            el("note").value = "";
            await slots();
            status(action === "book" ? "예약했어요." : "예약을 취소했어요.");
          }
        } catch (e) {
          status(e.message);
        } finally {
          b.disabled = false;
        }
      };
    }
  }
}
function closePreview() {
  booking = null;
  el("confirmSlot").hidden = true;
}
on("bookSlot", async () => {
  const choice = booking;
  if (!choice) return;
  await api("appointments", { action: "book", ...choice });
  closePreview();
  el("note").value = "";
  await slots();
  status("예약했어요.");
});
on("backSlot", closePreview);
on("careMap", () => {
  const area = el("careArea").value.trim();
  const query = area ? area + " 병원" : "내 근처 병원";
  return native("open", {url: "https://www.google.com/maps/search/?api=1&query=" + encodeURIComponent(query)});
});
on("loadSlots", async () => {
  closePreview();
  await slots();
});
function showAccountDeletion() {
  el("erasePanel").hidden = false;
  el("cancelErasure").focus();
}
on("accountSettings", showAccountDeletion);
let accountOnly = false;
on("cancelErasure", () => {
  if (accountOnly) return native("close");
  el("erasePanel").hidden = true;
});
on("confirmErasure", async () => {
  status("계정과 기록을 삭제하고 있어요.");
  await native("eraseAccount");
});

async function init() {
  const data = await native("bootstrap");
  demo = data.demo;
  selected = data.date;
  entries = data.entries || {};
  habits = data.habits || [];
  el("mode").textContent = demo ? "합성 데모" : "";
  el("consent").checked = data.consent;
  el("date").max = iso(today);
  if (data.privacy) {
    accountOnly = true;
    document.querySelector("nav").hidden = true;
    el("journal").hidden = true;
    for (const child of el("erasePanel").parentElement.children) child.hidden = child.id !== "erasePanel";
    showAccountDeletion();
    return;
  }
  loadEntry();
  if (data.chatHome) {
    if (data.chatSession) session = data.chatSession;
    document.body.classList.add("phone-chat");
    document.querySelector('[data-tab="chat"]').hidden = false;
    document.querySelector('[data-tab="voice"]').hidden = true;
    el("openVoiceJournal").hidden = false;
    window.setupPhoneChat(data);
  }
  await show(data.chatHome ? "chat" : "journal");
  if (data.reviewSharing) await showPrivacy();
}
document.addEventListener("DOMContentLoaded", () => init().catch((e) => status(e.message)));
