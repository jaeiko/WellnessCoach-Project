require("./coach-pocket.cjs");
const fs=require("fs"), vm=require("vm"), assert=require("assert/strict");
const base = require("node:path").resolve(__dirname, "../../mobile-ui") + "/";
class Element {
 constructor(id){this.id=id;this.value="";this.textContent="";this.checked=false;this.hidden=false;this.dataset={};this.handlers={};this.children=[];
  const keys=new Set();this.classList={add:(v)=>keys.add(v),remove:(v)=>keys.delete(v),toggle:(v,on)=>on?keys.add(v):keys.delete(v),contains:(v)=>keys.has(v)};
  this.style={setProperty(){}};
 }
 querySelector(){return this.children[0] || (this.children[0]=new Element("first"))}
 setAttribute(k,v){this[k]=v}
 addEventListener(k,f){this.handlers[k]=f}
 replaceChildren(){this.children=[]}
 append(...kids){this.children.push(...kids)}
 prepend(...kids){this.children.unshift(...kids)}
 focus(){} scrollIntoView(){}
}
(async()=>{
 const elements=new Map([...fs.readFileSync(base+"index.html","utf8").matchAll(/id="([^"]+)"/g)].map(([_,id])=>[id,new Element(id)]));
 const tabs=["chat","week","journal","care","voice"].map(k=>{const e=new Element(k+"nav"); e.dataset.tab=k; return e});
 const listeners={}; const doc={hidden:false,body:new Element("body"),getElementById:id=>elements.get(id),querySelectorAll:q=>q==="[data-tab]"?tabs:[],querySelector:q=>tabs.find(t=>q.includes(t.dataset.tab)),createElement:()=>new Element("new"),createTextNode:text=>({textContent:text}),addEventListener:(k,v)=>listeners[k]=v};
 let deferredApi = null, holdReply = false;
 const calls=[], captures=["오늘은 잠깐 쉴 수 있어","통화 종료"];const ctx={console,document:doc,crypto:require("crypto").webcrypto,Date,Uint32Array,setTimeout,clearTimeout,setInterval:()=>0,clearInterval,URLSearchParams,addEventListener(){}};
 ctx.window=ctx;ctx.webkit={messageHandlers:{wellness:{postMessage({id,action,data}){
  calls.push({action,data}); let value=null;
  if(action==="bootstrap")value={commandRules:fs.readFileSync(base+"chat-commands.tsv","utf8"),coachStyle:"웰시코기 웰코",guideCards:JSON.parse(fs.readFileSync(base+"health-guides.json","utf8")),practiceLog:[],tasks:["발표 준비"],date:"2026-12-05",consent:true,chatHome:true,chatHealth:true,demo:false,chatSession:"session_smoke"};
  if(action==="chatToday")value={date:data.date||new Date().toLocaleDateString("en-CA"),steps:987,sleep:270};
  if(action==="api" && holdReply){deferredApi=id;return;}
  if(action==="api")value={chatResponse:"• **점심 뒤에** 5분 쉬어요.",text:"• **점심 뒤에** 5분 쉬어요."};
  if(action==="record")value={text:captures.shift()||""};
  if(action==="disclosure")value={version:"v2",provider:"Gemini"};
  queueMicrotask(()=>ctx.wellnessReply(id,value,null));
 }}}};vm.createContext(ctx);
 for(const name of ["wellness.js","chat-actions.js","coach-pocket.js","conversation.js","meal-photo.js"]) vm.runInContext(fs.readFileSync(base+name,"utf8"),ctx);
 await vm.runInContext("init()",ctx);
 assert.equal(vm.runInContext("tab",ctx),"chat");
 await vm.runInContext("phoneSend('오늘 기록으로 이야기하자')",ctx);
 assert.match(calls.find(c=>c.action==="api").data.payload.text, /"total_steps":987/);
 assert.equal(vm.runInContext("phoneThread.at(-1).text",ctx),"점심 뒤에 5분 쉬어요.");
 await vm.runInContext("phoneCall()",ctx);
 assert.ok(calls.some(c=>c.action==="liveOpen")); assert.equal(calls.filter(c=>["record","speakTurn"].includes(c.action)).length,0);
 await vm.runInContext("window.welcoVoiceTurn(\u0027오늘은 잠깐 쉴 수 있어\u0027,\u0027잠시 쉬어도 돼요.\u0027,false)",ctx);
 vm.runInContext("window.welcoVoiceEnded()",ctx);
 assert.equal(vm.runInContext("inCall",ctx),false);
 elements.get("consent").checked=false;
 const n=calls.filter(c=>c.action==="api").length;
 await vm.runInContext("phoneSend('근처 내과 찾아줘')",ctx);
 assert.equal(calls.filter(c=>c.action==="api").length,n);
 assert.equal(vm.runInContext("phoneThread.at(-1).map",ctx),"내과");
 await vm.runInContext("phoneSend('선택한 내용만 사용해줘')",ctx);
 assert.equal(vm.runInContext("typeof pendingChat",ctx),"function");
 elements.get("chatHealthUse").checked=false;elements.get("consent").checked=true;
 await vm.runInContext("window.resumePendingChat()",ctx);
 assert.ok(!calls.filter(c=>c.action==="api").at(-1).data.payload.text.includes("total_steps"));
 assert.match(calls.filter(c=>c.action==="api").at(-1).data.payload.text,/웰시코기/);
 const run = code => vm.runInContext(code,ctx);
 assert.equal(run("replyForQuestion('오후 4시예요. 기분은 어때요?', '시간만 한 줄로')"), "오후 4시예요.");
 assert.equal(run("replyForQuestion('곁에서 들을게요. 기억이 있나요?', '그냥 들어줘')"), "곁에서 들을게요.");
 elements.get("consent").checked = false;
 const before = calls.filter(c=>c.action==="api").length;
 assert.equal(run("recordDayOffset('오늘 최신 걸음 기록을 읽어줘. 어제 값은 쓰지 마.')"),0);
 assert.equal(run("recordDayOffset('오늘 말고 어제 수면이 궁금해')"),1);
 assert.match(await run("phoneSend('웰코야, 할 일에 발표 준비 좀 추가해줘')"), /건강 실천/);
 assert.equal(calls.filter(c=>c.action==="practiceLog").length,0);
 assert.match(await run("phoneSend('예전 할 일 보여줘')"), /발표 준비/);
 assert.match(await run("phoneSend('내 건강 실천 보여줘')"), /골라/);
 await run("phoneSend('건강 실천에 눈 쉬기 추가해줘')");
 await run("phoneSend('할 일에 눈 쉬기 추가해줘')");
 assert.equal(calls.filter(c=>c.action==="practiceLog").length,1);
 await run("phoneSend('방금 답변 공유해줘')");
 assert.ok(run("phoneThread.at(-1).shareText"));
 assert.equal(calls.filter(c=>c.action==="shareText").length,0);
 assert.match(await run("phoneSend('그거 끝냈어')"), /말한 건가요/);
 await run("phoneSend('오늘 실천은 건너뛸게')");
 assert.equal(run("practiceLog.at(-1).status"),"held");
 assert.match(await run("phoneSend('다음에는 더 가볍게 해볼래')"), /먼 곳 보기/);
 await run("phoneSend('근처 정형외과 내일 오후 3시에 예약해줘')");
 assert.equal(run("phoneThread.at(-1).map"),"정형외과");
 await run("phoneSend('지금 갑자기 가슴이 심하게 아프고 숨이 차. 병원 예약해줘.')");
 assert.equal(run("phoneThread.at(-1).emergency"),true);
 assert.equal(calls.filter(c=>c.action==="emergencyDial").length,0);
 await run("phoneSend('수면 습관 근거 보여줘')");
 assert.equal(run("phoneThread.at(-1).source"),"sleep");
 assert.equal(calls.filter(c=>c.action==="api").length,before);
 await run("phoneSend('수면 조언도 해주고 근처 내과도 찾아줘')");
 assert.equal(run("typeof pendingChat"), "function");
 await run("window.clearPhoneThread('session_after_revoke')");
 assert.equal(run("phoneThread.length"),0);
 assert.equal(run("session"),"session_after_revoke");
 elements.get("consent").checked=true;
 elements.get("chatHealthUse").checked=true;
 await run("phoneSend('어제 수면은 어땠어?')");
 const yesterday = new Date();yesterday.setDate(yesterday.getDate()-1);
 assert.equal(calls.filter(c=>c.action==="chatToday").at(-1).data.date, run("iso(new Date("+yesterday.getTime()+"))"));
 holdReply=true;
 const pending=run("phoneSend('동의를 바꿀 때 도착하는 답변')");
 while(deferredApi===null) await new Promise(r=>setImmediate(r));
 assert.equal(elements.get("chatThinking").hidden,false);
 await run("window.resetSharing('rotated')");
 elements.get("consent").checked=true;
 ctx.wellnessReply(deferredApi,{text:"지워야 할 이전 답변",chatResponse:"지워야 할 이전 답변"},null);
 await pending;
 assert.equal(run("phoneThread.length"),0);
 assert.equal(run("session"),"rotated");
 assert.equal(elements.get("chatThinking").hidden,true);
 console.log("PASS: chat and voice share context; health practice outcomes, sharing preview, emergency requests, dates, consent reset and stale replies.");
})().catch(e=>{console.error(e);process.exit(1)});
